package com.svedentsov.qa.audit.release;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditEventDefinition;
import com.svedentsov.qa.audit.release.AuditReleaseArtifactValidator.ArtifactType;
import com.svedentsov.qa.audit.release.AuditReleaseArtifactValidator.ExpectedArtifact;
import com.svedentsov.qa.audit.release.AuditReleaseArtifactValidator.ValidatedArtifact;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates the immutable evidence pack consumed by the Audit release gate.
 *
 * <p>The validator proves that release claims are bound to an externally supplied build and
 * commit, the current Flyway/catalog contract, and the exact bytes plus type-specific semantics
 * of a complete set of evidence artifacts. Human sign-off authenticity remains an external trust
 * boundary; this class deliberately does not claim to provide a digital-signature or
 * identity-verification mechanism.</p>
 */
public final class AuditReleaseEvidenceValidator {

    public static final int SCHEMA_VERSION = 2;
    public static final String EVIDENCE_TYPE = "AUDIT_RELEASE_READINESS";
    public static final String CURRENT_FLYWAY_HEAD = "V430";
    public static final String CURRENT_CATALOG_VERSION = "audit-catalog-v1";
    public static final String TARGET_UI_BASE_URL = "http://localhost:8080";
    public static final long MAX_MANIFEST_BYTES = 1024L * 1024L;
    public static final long MAX_ARTIFACT_BYTES = AuditReleaseArtifactValidator.MAX_STRUCTURED_ARTIFACT_BYTES;

    private static final Duration ALLOWED_CLOCK_SKEW = Duration.ofMinutes(5);
    private static final Pattern COMMIT_ID = Pattern.compile("[0-9a-f]{40}(?:[0-9a-f]{24})?");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern BUILD_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{2,127}");
    private static final Pattern ARTIFACT_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{2,127}");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)(^|[^a-z0-9])(tbd|todo|pending|replace[-_ ]?with|change[-_ ]?me|placeholder)([^a-z0-9]|$)"
    );
    private static final Set<String> REQUIRED_PRIVACY_SURFACES = Set.of(
            "DB", "API", "LOGS", "METRICS", "BROWSER", "EXPORT"
    );
    private static final List<String> REQUIRED_GATES = List.of("G0", "G1", "G2", "G3", "G4", "G5", "G6");

    private final Clock clock;
    private final ObjectMapper mapper;
    private final AuditReleaseArtifactValidator artifactValidator;
    private final long maxManifestBytes;
    private final long maxArtifactBytes;

    public AuditReleaseEvidenceValidator(Clock clock) {
        this(clock, MAX_MANIFEST_BYTES, MAX_ARTIFACT_BYTES);
    }

    AuditReleaseEvidenceValidator(Clock clock, long maxManifestBytes, long maxArtifactBytes) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxManifestBytes <= 0 || maxManifestBytes > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("maxManifestBytes is outside the production bound");
        }
        if (maxArtifactBytes <= 0 || maxArtifactBytes > MAX_ARTIFACT_BYTES) {
            throw new IllegalArgumentException("maxArtifactBytes is outside the production bound");
        }
        this.maxManifestBytes = maxManifestBytes;
        this.maxArtifactBytes = maxArtifactBytes;
        JsonFactory factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.mapper = new ObjectMapper(factory)
                .findAndRegisterModules()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
        this.artifactValidator = new AuditReleaseArtifactValidator();
    }

    public ValidationSummary validate(Path manifestPath, ExpectedBindings expectedBindings) {
        Objects.requireNonNull(manifestPath, "manifestPath");
        ExpectedBindings expected = validateExpectedBindings(expectedBindings);
        Instant observedNow = clock.instant();
        Path manifest = manifestPath.toAbsolutePath().normalize();

        rejectSymbolicLink(manifest, "manifest");
        if (!Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) {
            throw invalid("manifest must be a regular file: " + manifest);
        }
        long manifestSize = fileSize(manifest, "manifest");
        if (manifestSize <= 0 || manifestSize > maxManifestBytes) {
            throw invalid("manifest size must be between 1 and " + maxManifestBytes + " bytes");
        }

        JsonNode tree;
        Manifest value;
        try {
            byte[] bytes = readBounded(manifest, maxManifestBytes, "manifest");
            tree = mapper.readTree(bytes);
            if (tree == null || !tree.isObject()) {
                throw invalid("manifest root must be a JSON object");
            }
            rejectPlaceholders(tree, "$", new HashSet<>());
            value = mapper.treeToValue(tree, Manifest.class);
        } catch (AuditReleaseEvidenceValidationException error) {
            throw error;
        } catch (JsonProcessingException error) {
            throw invalid("manifest JSON is not strict schema v2: " + safeMessage(error), error);
        } catch (IOException error) {
            throw invalid("manifest cannot be read: " + manifest, error);
        }

        validateHeader(value, expected, observedNow);
        Path evidenceRoot = realParent(manifest);
        ArtifactIndex artifacts = validateArtifacts(value, expected, evidenceRoot, observedNow);
        Set<String> referencedArtifactIds = new LinkedHashSet<>();

        validateGates(value.gates(), artifacts, referencedArtifactIds);
        validateCoverage(value.coverage(), artifacts, referencedArtifactIds);
        validatePrivacy(value.privacyScan(), artifacts, referencedArtifactIds);
        validateTargetUiJourneys(value.targetUiJourneys(), value.binding().generatedAt(), artifacts,
                referencedArtifactIds);
        validateAccessibilityReview(value.accessibilityReview(), value.binding().generatedAt(), artifacts,
                referencedArtifactIds);
        validateStatusArtifact(value.performance(), "performance", ArtifactType.PERFORMANCE_REPORT,
                "APPROVED_PROFILE", artifacts, referencedArtifactIds);
        validateStatusArtifact(value.migrationBackfillRetention(), "migrationBackfillRetention",
                ArtifactType.MIGRATION_BACKFILL_RETENTION, "RELEASE_SCOPE", artifacts,
                referencedArtifactIds);
        validateReleaseBlockers(value.releaseBlockers());
        validateSignOffs(value.signOffs(), value.binding().generatedAt(), artifacts,
                referencedArtifactIds);
        validateDrills(value.drills(), value.binding().generatedAt(), artifacts,
                referencedArtifactIds);
        validateObservation(value.observation(), value.binding().generatedAt(), artifacts,
                referencedArtifactIds);

        if (!referencedArtifactIds.equals(artifacts.ids())) {
            Set<String> unreferenced = new LinkedHashSet<>(artifacts.ids());
            unreferenced.removeAll(referencedArtifactIds);
            throw invalid("artifacts contains unreferenced entries: " + unreferenced);
        }

        return new ValidationSummary(
                manifest,
                value.environment(),
                value.binding().commitId(),
                value.binding().buildId(),
                value.binding().flywayHead(),
                value.binding().catalogSha256(),
                value.binding().generatedAt(),
                artifacts.ids().size()
        );
    }

    public static String currentCatalogSha256() {
        StringBuilder canonical = new StringBuilder("audit-catalog-binding-v1\n");
        AuditEventCatalog.definitions().stream()
                .sorted(Comparator.comparing(AuditEventDefinition::eventType))
                .forEach(definition -> {
                    appendCanonical(canonical, "eventType", definition.eventType());
                    appendCanonical(canonical, "schemaVersion", Short.toString(definition.schemaVersion()));
                    appendCanonical(canonical, "category", definition.category().name());
                    appendCanonical(canonical, "action", definition.action());
                    appendCanonical(canonical, "severity", definition.severity().name());
                    appendCanonical(canonical, "summaryCode", definition.summaryCode());
                    appendCanonical(canonical, "dataClassification", definition.dataClassification().name());
                    appendCanonical(canonical, "retentionClass", definition.retentionClass());
                    appendCanonical(canonical, "requiredMetadataKeys", sorted(definition.requiredMetadataKeys()));
                    appendCanonical(canonical, "allowedMetadataKeys", sorted(definition.allowedMetadataKeys()));
                    appendCanonical(canonical, "allowedChangeFields", sorted(definition.allowedChangeFields()));
                    canonical.append("--\n");
                });
        return sha256(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void validateHeader(Manifest manifest, ExpectedBindings expected, Instant observedNow) {
        require(manifest != null, "manifest body is required");
        require(manifest.schemaVersion() == SCHEMA_VERSION,
                "schemaVersion must be " + SCHEMA_VERSION);
        require(EVIDENCE_TYPE.equals(manifest.evidenceType()),
                "evidenceType must be " + EVIDENCE_TYPE);
        require("PRODUCTION".equals(manifest.environment()),
                "environment must be PRODUCTION for final release evidence");

        Binding binding = required(manifest.binding(), "binding");
        validateCommitId(binding.commitId(), "binding.commitId");
        validateBuildId(binding.buildId(), "binding.buildId");
        require(expected.commitId().equals(binding.commitId()),
                "binding.commitId does not match the gate-supplied commit");
        require(expected.buildId().equals(binding.buildId()),
                "binding.buildId does not match the gate-supplied build");
        require(CURRENT_FLYWAY_HEAD.equals(binding.flywayHead()),
                "binding.flywayHead must match " + CURRENT_FLYWAY_HEAD);
        require(CURRENT_CATALOG_VERSION.equals(binding.catalogVersion()),
                "binding.catalogVersion must match " + CURRENT_CATALOG_VERSION);
        validateSha256(binding.catalogSha256(), "binding.catalogSha256");
        require(currentCatalogSha256().equals(binding.catalogSha256()),
                "binding.catalogSha256 does not match the current Audit catalog");
        Instant generatedAt = required(binding.generatedAt(), "binding.generatedAt");
        require(!generatedAt.isAfter(observedNow.plus(ALLOWED_CLOCK_SKEW)),
                "binding.generatedAt is later than observedNow + 5 minutes");
    }

    private ArtifactIndex validateArtifacts(
            Manifest manifest,
            ExpectedBindings expected,
            Path evidenceRoot,
            Instant observedNow
    ) {
        List<Artifact> entries = required(manifest.artifacts(), "artifacts");
        require(!entries.isEmpty(), "artifacts must not be empty");
        Instant generatedAt = manifest.binding().generatedAt();
        Map<String, Artifact> byId = new HashMap<>();
        Map<String, ValidatedArtifact> documents = new HashMap<>();
        List<Path> realPaths = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();

        for (int index = 0; index < entries.size(); index++) {
            Artifact artifact = required(entries.get(index), "artifacts[" + index + "]");
            String prefix = "artifacts[" + index + "]";
            String id = requirePattern(artifact.id(), ARTIFACT_ID, prefix + ".id");
            require(byId.putIfAbsent(id, artifact) == null, "duplicate artifact id: " + id);
            ids.add(id);
            required(artifact.type(), prefix + ".type");
            requireBoundedText(artifact.subject(), 128, prefix + ".subject");
            validateSha256(artifact.sha256(), prefix + ".sha256");
            validateCommitId(artifact.commitId(), prefix + ".commitId");
            validateBuildId(artifact.buildId(), prefix + ".buildId");
            require(expected.commitId().equals(artifact.commitId()),
                    prefix + ".commitId does not match the gate-supplied commit");
            require(expected.buildId().equals(artifact.buildId()),
                    prefix + ".buildId does not match the gate-supplied build");
            Instant producedAt = required(artifact.producedAt(), prefix + ".producedAt");
            require(!producedAt.isAfter(generatedAt), prefix + ".producedAt is after binding.generatedAt");
            require(!producedAt.isAfter(observedNow.plus(ALLOWED_CLOCK_SKEW)),
                    prefix + ".producedAt is later than observedNow + 5 minutes");

            Path resolved = resolveArtifact(evidenceRoot, artifact.path(), prefix + ".path");
            require(resolved.getFileName().toString().endsWith(".json"),
                    prefix + ".path must reference a .json artifact");
            rejectSymlinkComponents(evidenceRoot, resolved, prefix + ".path");
            if (!Files.isRegularFile(resolved, LinkOption.NOFOLLOW_LINKS)) {
                throw invalid(prefix + ".path must resolve to a regular file");
            }
            long size = fileSize(resolved, prefix + ".path");
            require(size > 0, prefix + ".path must not be empty");
            long structuredLimit = Math.min(
                    maxArtifactBytes, AuditReleaseArtifactValidator.MAX_STRUCTURED_ARTIFACT_BYTES);
            require(size <= structuredLimit,
                    prefix + ".path exceeds the " + structuredLimit + " byte structured-artifact limit");
            Path real = toRealPath(resolved, prefix + ".path");
            require(real.startsWith(evidenceRoot), prefix + ".path escapes the evidence root");
            rejectDuplicatePhysicalFile(realPaths, real, prefix + ".path");
            realPaths.add(real);
            byte[] bytes = readBounded(resolved, structuredLimit, prefix + ".path");
            String actualHash = sha256(bytes);
            require(actualHash.equals(artifact.sha256()), prefix + ".sha256 does not match file bytes");
            ValidatedArtifact document = artifactValidator.validate(
                    bytes,
                    new ExpectedArtifact(
                            id,
                            artifact.type(),
                            artifact.subject(),
                            expected.commitId(),
                            expected.buildId(),
                            producedAt
                    ),
                    generatedAt
            );
            documents.put(id, document);
        }

        return new ArtifactIndex(Map.copyOf(byId), Map.copyOf(documents), Set.copyOf(ids));
    }

    private void validateGates(
            Map<String, GateEvidence> gates,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        Map<String, GateEvidence> value = required(gates, "gates");
        Set<String> expectedKeys = new LinkedHashSet<>(REQUIRED_GATES);
        expectedKeys.add("EXPORT");
        require(value.keySet().equals(expectedKeys), "gates must contain exactly G0..G6 and EXPORT");
        for (String gate : REQUIRED_GATES) {
            GateEvidence evidence = required(value.get(gate), "gates." + gate);
            require("PASS".equals(evidence.status()), "gates." + gate + ".status must be PASS");
            reference(artifacts, referenced, evidence.artifactId(), ArtifactType.GATE_RESULT, gate,
                    "gates." + gate + ".artifactId");
        }

        GateEvidence export = required(value.get("EXPORT"), "gates.EXPORT");
        if ("PASS".equals(export.status())) {
            reference(artifacts, referenced, export.artifactId(), ArtifactType.EXPORT_GATE_RESULT,
                    "EXPORT", "gates.EXPORT.artifactId");
        } else if ("OFF".equals(export.status())) {
            reference(artifacts, referenced, export.artifactId(), ArtifactType.FEATURE_FLAG_STATE,
                    "EXPORT", "gates.EXPORT.artifactId");
        } else {
            throw invalid("gates.EXPORT.status must be PASS or OFF");
        }
    }

    private void validateCoverage(
            Coverage coverage,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        Coverage value = required(coverage, "coverage");
        require(value.expected() > 0, "coverage.expected must be positive");
        require(value.actual() == value.expected(), "coverage.actual must equal coverage.expected");
        require(Double.compare(value.ratio(), 1.0d) == 0, "coverage.ratio must equal 1.0");
        require(value.reconciliationHealthy(), "coverage.reconciliationHealthy must be true");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.PRODUCER_COVERAGE,
                "P0_RUNTIME", "coverage.artifactId");
        require(document.integer("expected") == value.expected(),
                "coverage.expected does not match its artifact");
        require(document.integer("actual") == value.actual(),
                "coverage.actual does not match its artifact");
        require(Double.compare(document.decimal("ratio"), value.ratio()) == 0,
                "coverage.ratio does not match its artifact");
        require(document.bool("reconciliationHealthy") == value.reconciliationHealthy(),
                "coverage.reconciliationHealthy does not match its artifact");
    }

    private void validatePrivacy(
            PrivacyScan privacy,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        PrivacyScan value = required(privacy, "privacyScan");
        require("PASSED".equals(value.status()), "privacyScan.status must be PASSED");
        Long findings = required(value.findings(), "privacyScan.findings");
        require(findings == 0, "privacyScan.findings must be zero");
        List<String> surfaces = required(value.surfaces(), "privacyScan.surfaces");
        require(surfaces.size() == new HashSet<>(surfaces).size(),
                "privacyScan.surfaces must not contain duplicates");
        require(Set.copyOf(surfaces).equals(REQUIRED_PRIVACY_SURFACES),
                "privacyScan.surfaces must contain exactly " + REQUIRED_PRIVACY_SURFACES);
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.PRIVACY_SCAN,
                "ALL_SURFACES", "privacyScan.artifactId");
        require(document.integer("findings") == value.findings(),
                "privacyScan.findings does not match its artifact");
        require(document.strings("surfaces").equals(Set.copyOf(value.surfaces())),
                "privacyScan.surfaces does not match its artifact");
    }

    private void validateStatusArtifact(
            StatusArtifact status,
            String field,
            ArtifactType type,
            String subject,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        StatusArtifact value = required(status, field);
        require("PASSED".equals(value.status()), field + ".status must be PASSED");
        reference(artifacts, referenced, value.artifactId(), type, subject, field + ".artifactId");
    }

    private void validateTargetUiJourneys(
            TargetUiJourneys journeys,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        TargetUiJourneys value = required(journeys, "targetUiJourneys");
        validateCompletedInterval(value.status(), value.startedAt(), value.finishedAt(), generatedAt,
                "targetUiJourneys");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.TARGET_UI_JOURNEYS,
                "INV-006", "targetUiJourneys.artifactId");
        require(value.startedAt().equals(document.instant("startedAt")),
                "targetUiJourneys.startedAt does not match its artifact");
        require(value.finishedAt().equals(document.instant("finishedAt")),
                "targetUiJourneys.finishedAt does not match its artifact");
        require(TARGET_UI_BASE_URL.equals(document.text("targetBaseUrl")),
                "targetUiJourneys artifact targetBaseUrl must be exactly " + TARGET_UI_BASE_URL);
        require(document.details().path("operators").size() == 2,
                "targetUiJourneys artifact must bind two operators");
        require(document.details().path("journeys").size() == 3,
                "targetUiJourneys artifact must bind three domains");
    }

    private void validateAccessibilityReview(
            AccessibilityReview review,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        AccessibilityReview value = required(review, "accessibilityReview");
        validateCompletedInterval(value.status(), value.startedAt(), value.finishedAt(), generatedAt,
                "accessibilityReview");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.ACCESSIBILITY_REVIEW,
                "AUD-GATE-5-04", "accessibilityReview.artifactId");
        require(value.startedAt().equals(document.instant("startedAt")),
                "accessibilityReview.startedAt does not match its artifact");
        require(value.finishedAt().equals(document.instant("finishedAt")),
                "accessibilityReview.finishedAt does not match its artifact");
        require("ACCESSIBILITY_REVIEWER".equals(document.details().path("reviewer").path("role").asText()),
                "accessibilityReview artifact must bind an accessibility reviewer");
        require(document.details().path("states").size() == 6,
                "accessibilityReview artifact must bind six mandatory Audit states");
    }

    private void validateReleaseBlockers(List<String> blockers) {
        List<String> value = required(blockers, "releaseBlockers");
        require(value.isEmpty(), "releaseBlockers must be empty");
    }

    private void validateSignOffs(
            SignOffs signOffs,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        SignOffs value = required(signOffs, "signOffs");
        validateSignOff("product", value.product(), generatedAt, artifacts, referenced);
        validateSignOff("security", value.security(), generatedAt, artifacts, referenced);
        validateSignOff("privacy", value.privacy(), generatedAt, artifacts, referenced);
        validateSignOff("operations", value.operations(), generatedAt, artifacts, referenced);
    }

    private void validateSignOff(
            String ownerType,
            SignOff signOff,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        String field = "signOffs." + ownerType;
        SignOff value = required(signOff, field);
        require("APPROVED".equals(value.status()), field + ".status must be APPROVED");
        requireBoundedText(value.owner(), 200, field + ".owner");
        Instant decidedAt = required(value.decidedAt(), field + ".decidedAt");
        require(!decidedAt.isAfter(generatedAt), field + ".decidedAt is after binding.generatedAt");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.SIGN_OFF, ownerType,
                field + ".artifactId");
        require(value.owner().equals(document.text("owner")),
                field + ".owner does not match its artifact");
        require(value.decidedAt().equals(document.instant("decidedAt")),
                field + ".decidedAt does not match its artifact");
    }

    private void validateDrills(
            Drills drills,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        Drills value = required(drills, "drills");
        validateDrill("migrationUpgrade", value.migrationUpgrade(), generatedAt, artifacts, referenced);
        validateDrill("backfillReconciliation", value.backfillReconciliation(), generatedAt, artifacts,
                referenced);
        validateDrill("retentionPurge", value.retentionPurge(), generatedAt, artifacts, referenced);
        validateDrill("backupRestore", value.backupRestore(), generatedAt, artifacts, referenced);
        validateDrill("failedExportCleanup", value.failedExportCleanup(), generatedAt, artifacts, referenced);
        validateDrill("alertFiringRecovery", value.alertFiringRecovery(), generatedAt, artifacts, referenced);
        validateRollback(value.rollbackReplay(), generatedAt, artifacts, referenced);
        validateDrill("suspectedTampering", value.suspectedTampering(), generatedAt, artifacts, referenced);
    }

    private void validateDrill(
            String drillName,
            Drill drill,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        String field = "drills." + drillName;
        Drill value = required(drill, field);
        validateCompletedInterval(value.status(), value.startedAt(), value.finishedAt(), generatedAt, field);
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.OPERATIONAL_DRILL, drillName,
                field + ".artifactId");
        require(value.startedAt().equals(document.instant("startedAt")),
                field + ".startedAt does not match its artifact");
        require(value.finishedAt().equals(document.instant("finishedAt")),
                field + ".finishedAt does not match its artifact");
    }

    private void validateRollback(
            RollbackDrill rollback,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        String field = "drills.rollbackReplay";
        RollbackDrill value = required(rollback, field);
        validateCompletedInterval(value.status(), value.startedAt(), value.finishedAt(), generatedAt, field);
        Boolean canonicalEvidenceDeleted = required(
                value.canonicalEvidenceDeleted(), field + ".canonicalEvidenceDeleted");
        require(!canonicalEvidenceDeleted, field + ".canonicalEvidenceDeleted must be false");
        require(value.reconciliationHealthy(), field + ".reconciliationHealthy must be true");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.ROLLBACK_DRILL,
                "rollbackReplay", field + ".artifactId");
        require(value.startedAt().equals(document.instant("startedAt")),
                field + ".startedAt does not match its artifact");
        require(value.finishedAt().equals(document.instant("finishedAt")),
                field + ".finishedAt does not match its artifact");
        require(value.canonicalEvidenceDeleted() == document.bool("canonicalEvidenceDeleted"),
                field + ".canonicalEvidenceDeleted does not match its artifact");
        require(value.reconciliationHealthy() == document.bool("reconciliationHealthy"),
                field + ".reconciliationHealthy does not match its artifact");
    }

    private void validateObservation(
            Observation observation,
            Instant generatedAt,
            ArtifactIndex artifacts,
            Set<String> referenced
    ) {
        Observation value = required(observation, "observation");
        require("COMPLETE".equals(value.status()), "observation.status must be COMPLETE");
        Instant startedAt = required(value.startedAt(), "observation.startedAt");
        Instant finishedAt = required(value.finishedAt(), "observation.finishedAt");
        require(startedAt.isBefore(finishedAt), "observation.startedAt must be before observation.finishedAt");
        require(!finishedAt.isAfter(generatedAt), "observation.finishedAt is after binding.generatedAt");
        require(value.minimumHours() >= 24 && value.minimumHours() <= 72,
                "observation.minimumHours must be between 24 and 72");
        require(!Duration.between(startedAt, finishedAt).isNegative()
                        && Duration.between(startedAt, finishedAt).compareTo(Duration.ofHours(value.minimumHours())) >= 0,
                "observation duration is shorter than observation.minimumHours");
        ValidatedArtifact document = reference(
                artifacts, referenced, value.artifactId(), ArtifactType.OBSERVATION_REPORT,
                "POST_RELEASE", "observation.artifactId");
        require(value.startedAt().equals(document.instant("startedAt")),
                "observation.startedAt does not match its artifact");
        require(value.finishedAt().equals(document.instant("finishedAt")),
                "observation.finishedAt does not match its artifact");
        require(value.minimumHours() == document.integer("minimumHours"),
                "observation.minimumHours does not match its artifact");
    }

    private void validateCompletedInterval(
            String status,
            Instant startedAt,
            Instant finishedAt,
            Instant generatedAt,
            String field
    ) {
        require("PASSED".equals(status), field + ".status must be PASSED");
        Instant start = required(startedAt, field + ".startedAt");
        Instant finish = required(finishedAt, field + ".finishedAt");
        require(start.isBefore(finish), field + ".startedAt must be before finishedAt");
        require(!finish.isAfter(generatedAt), field + ".finishedAt is after binding.generatedAt");
    }

    private ValidatedArtifact reference(
            ArtifactIndex artifacts,
            Set<String> referenced,
            String artifactId,
            ArtifactType expectedType,
            String expectedSubject,
            String field
    ) {
        String id = requirePattern(artifactId, ARTIFACT_ID, field);
        Artifact artifact = artifacts.byId().get(id);
        require(artifact != null, field + " references a missing artifact: " + id);
        require(artifact.type() == expectedType,
                field + " must reference artifact type " + expectedType);
        require(expectedSubject.equals(artifact.subject()),
                field + " must reference artifact subject " + expectedSubject);
        referenced.add(id);
        ValidatedArtifact document = artifacts.documents().get(id);
        require(document != null, field + " references an artifact without validated content: " + id);
        return document;
    }

    private static ExpectedBindings validateExpectedBindings(ExpectedBindings expectedBindings) {
        ExpectedBindings expected = required(expectedBindings, "expectedBindings");
        validateCommitId(expected.commitId(), "expectedBindings.commitId");
        validateBuildId(expected.buildId(), "expectedBindings.buildId");
        return expected;
    }

    private static Path resolveArtifact(Path root, String rawPath, String field) {
        String value = requireBoundedText(rawPath, 1024, field);
        final Path relative;
        try {
            relative = Path.of(value);
        } catch (RuntimeException error) {
            throw invalid(field + " is not a valid filesystem path", error);
        }
        require(!relative.isAbsolute(), field + " must be relative to the evidence root");
        for (Path component : relative) {
            require(!"..".equals(component.toString()), field + " must not contain parent traversal");
        }
        Path normalized = relative.normalize();
        require(normalized.getNameCount() > 0, field + " must name a file");
        require(!normalized.startsWith(".."), field + " must not contain parent traversal");
        Path resolved = root.resolve(normalized).normalize();
        require(resolved.startsWith(root), field + " escapes the evidence root");
        return resolved;
    }

    private static void rejectSymlinkComponents(Path root, Path artifact, String field) {
        Path relative = root.relativize(artifact);
        Path current = root;
        for (Path component : relative) {
            current = current.resolve(component);
            rejectSymbolicLink(current, field);
        }
    }

    private static void rejectSymbolicLink(Path path, String field) {
        if (Files.isSymbolicLink(path)) {
            throw invalid(field + " must not use symbolic links");
        }
    }

    private static Path realParent(Path manifest) {
        Path parent = manifest.getParent();
        require(parent != null, "manifest must have a parent directory");
        return toRealPath(parent, "manifest parent");
    }

    private static Path toRealPath(Path path, String field) {
        try {
            return path.toRealPath();
        } catch (IOException error) {
            throw invalid(field + " cannot be resolved", error);
        }
    }

    private static void rejectDuplicatePhysicalFile(List<Path> accepted, Path candidate, String field) {
        for (Path existing : accepted) {
            try {
                require(!Files.isSameFile(existing, candidate),
                        "multiple artifact entries reference the same file: " + candidate);
            } catch (AuditReleaseEvidenceValidationException error) {
                throw error;
            } catch (IOException error) {
                throw invalid(field + " file identity cannot be verified", error);
            }
        }
    }

    private static long fileSize(Path path, String field) {
        try {
            return Files.size(path);
        } catch (IOException error) {
            throw invalid(field + " size cannot be read", error);
        }
    }

    private static byte[] readBounded(Path path, long limit, String field) {
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = Files.newInputStream(path);
             ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(limit, 64 * 1024))) {
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > limit) {
                    throw invalid(field + " exceeds the " + limit + " byte limit while being read");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (AuditReleaseEvidenceValidationException error) {
            throw error;
        } catch (IOException error) {
            throw invalid(field + " cannot be read", error);
        }
    }

    private static String sha256(byte[] value) {
        return HexFormat.of().formatHex(sha256Digest().digest(value));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static void rejectPlaceholders(JsonNode node, String path, Set<JsonNode> visited) {
        if (node == null || !visited.add(node)) {
            return;
        }
        if (node.isTextual()) {
            String value = node.textValue();
            if (value == null || value.isBlank() || PLACEHOLDER.matcher(value).find()) {
                throw invalid("placeholder or blank text is forbidden at " + path);
            }
            return;
        }
        if (node.isObject()) {
            node.fields().forEachRemaining(entry ->
                    rejectPlaceholders(entry.getValue(), path + "." + entry.getKey(), visited));
        } else if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                rejectPlaceholders(node.get(index), path + "[" + index + "]", visited);
            }
        }
    }

    private static void appendCanonical(StringBuilder target, String field, String value) {
        String normalized = value == null ? "" : value;
        target.append(field.length()).append(':').append(field)
                .append('=').append(normalized.length()).append(':').append(normalized).append('\n');
    }

    private static void appendCanonical(StringBuilder target, String field, List<String> values) {
        appendCanonical(target, field, String.join("\u0000", values));
    }

    private static List<String> sorted(Set<String> values) {
        List<String> result = new ArrayList<>(values == null ? Set.of() : values);
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    private static void validateCommitId(String value, String field) {
        requirePattern(value, COMMIT_ID, field);
    }

    private static void validateBuildId(String value, String field) {
        requirePattern(value, BUILD_ID, field);
    }

    private static void validateSha256(String value, String field) {
        requirePattern(value, SHA_256, field);
    }

    private static String requirePattern(String value, Pattern pattern, String field) {
        String text = requireText(value, field);
        require(pattern.matcher(text).matches(), field + " has an invalid format");
        return text;
    }

    private static String requireText(String value, String field) {
        require(value != null && !value.isBlank(), field + " is required");
        return value;
    }

    private static String requireBoundedText(String value, int maximumLength, String field) {
        String text = requireText(value, field);
        require(text.length() <= maximumLength, field + " exceeds " + maximumLength + " characters");
        return text;
    }

    private static <T> T required(T value, String field) {
        require(value != null, field + " is required");
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw invalid(message);
        }
    }

    private static AuditReleaseEvidenceValidationException invalid(String message) {
        return new AuditReleaseEvidenceValidationException(message);
    }

    private static AuditReleaseEvidenceValidationException invalid(String message, Throwable cause) {
        return new AuditReleaseEvidenceValidationException(message, cause);
    }

    private static String safeMessage(JsonProcessingException error) {
        String original = error.getOriginalMessage();
        if (original == null || original.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return original.length() <= 240 ? original : original.substring(0, 240);
    }

    public record ExpectedBindings(String commitId, String buildId) {
    }

    public record ValidationSummary(
            Path manifest,
            String environment,
            String commitId,
            String buildId,
            String flywayHead,
            String catalogSha256,
            Instant generatedAt,
            int artifactCount
    ) {
    }

    public static final class AuditReleaseEvidenceValidationException extends IllegalArgumentException {
        public AuditReleaseEvidenceValidationException(String message) {
            super(message);
        }

        public AuditReleaseEvidenceValidationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private record Manifest(
            int schemaVersion,
            String evidenceType,
            String environment,
            Binding binding,
            Map<String, GateEvidence> gates,
            Coverage coverage,
            PrivacyScan privacyScan,
            TargetUiJourneys targetUiJourneys,
            AccessibilityReview accessibilityReview,
            StatusArtifact performance,
            StatusArtifact migrationBackfillRetention,
            List<String> releaseBlockers,
            SignOffs signOffs,
            Drills drills,
            Observation observation,
            List<Artifact> artifacts
    ) {
    }

    private record Binding(
            String commitId,
            String buildId,
            String flywayHead,
            String catalogVersion,
            String catalogSha256,
            Instant generatedAt
    ) {
    }

    private record GateEvidence(String status, String artifactId) {
    }

    private record Coverage(
            long expected,
            long actual,
            double ratio,
            boolean reconciliationHealthy,
            String artifactId
    ) {
    }

    private record PrivacyScan(String status, Long findings, List<String> surfaces, String artifactId) {
    }

    private record StatusArtifact(String status, String artifactId) {
    }

    private record TargetUiJourneys(
            String status,
            Instant startedAt,
            Instant finishedAt,
            String artifactId
    ) {
    }

    private record AccessibilityReview(
            String status,
            Instant startedAt,
            Instant finishedAt,
            String artifactId
    ) {
    }

    private record SignOffs(SignOff product, SignOff security, SignOff privacy, SignOff operations) {
    }

    private record SignOff(String status, String owner, Instant decidedAt, String artifactId) {
    }

    private record Drills(
            Drill migrationUpgrade,
            Drill backfillReconciliation,
            Drill retentionPurge,
            Drill backupRestore,
            Drill failedExportCleanup,
            Drill alertFiringRecovery,
            RollbackDrill rollbackReplay,
            Drill suspectedTampering
    ) {
    }

    private record Drill(String status, Instant startedAt, Instant finishedAt, String artifactId) {
    }

    private record RollbackDrill(
            String status,
            Instant startedAt,
            Instant finishedAt,
            Boolean canonicalEvidenceDeleted,
            boolean reconciliationHealthy,
            String artifactId
    ) {
    }

    private record Observation(
            String status,
            Instant startedAt,
            Instant finishedAt,
            long minimumHours,
            String artifactId
    ) {
    }

    private record Artifact(
            String id,
            ArtifactType type,
            String subject,
            String path,
            String sha256,
            Instant producedAt,
            String commitId,
            String buildId
    ) {
    }

    private record ArtifactIndex(
            Map<String, Artifact> byId,
            Map<String, ValidatedArtifact> documents,
            Set<String> ids
    ) {
    }
}
