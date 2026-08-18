package com.svedentsov.qa.audit.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditReleaseEvidenceValidatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final Instant OBSERVED_NOW = Instant.parse("2026-07-20T12:00:00Z");
    private static final Instant GENERATED_AT = Instant.parse("2026-07-20T11:55:00Z");
    private static final Instant ARTIFACT_PRODUCED_AT = Instant.parse("2026-07-20T11:50:00Z");
    private static final String COMMIT_ID = "a".repeat(40);
    private static final String BUILD_ID = "ci-build-20260720-001";

    @TempDir
    Path temp;

    @Test
    void acceptsCompletePackBoundToExactArtifactBytesAndCurrentContracts() throws Exception {
        Fixture fixture = validFixture(temp.resolve("valid"));

        AuditReleaseEvidenceValidator.ValidationSummary summary = fixture.validate();

        assertThat(summary.environment()).isEqualTo("PRODUCTION");
        assertThat(summary.commitId()).isEqualTo(COMMIT_ID);
        assertThat(summary.buildId()).isEqualTo(BUILD_ID);
        assertThat(summary.flywayHead()).isEqualTo("V430");
        assertThat(summary.catalogSha256()).isEqualTo(AuditReleaseEvidenceValidator.currentCatalogSha256());
        assertThat(summary.artifactCount()).isEqualTo(27);
    }

    @Test
    void targetUiEvidenceRequiresExactLocalhost8080BaseUrl() throws Exception {
        Fixture missing = validFixture(temp.resolve("target-ui-base-url-missing"));
        missing.artifactDocument("target-ui-journeys").withObject("details")
                .remove("targetBaseUrl");
        missing.writeArtifact("target-ui-journeys");
        missing.write();
        assertThatThrownBy(missing::validate)
                .hasMessageContaining("artifact.details fields must be exactly");

        Map<String, String> invalidValues = new LinkedHashMap<>();
        invalidValues.put("scheme", "https://localhost:8080");
        invalidValues.put("host", "http://127.0.0.1:8080");
        invalidValues.put("port", "http://localhost:8081");
        invalidValues.put("path", "http://localhost:8080/audit");
        for (Map.Entry<String, String> testCase : invalidValues.entrySet()) {
            Fixture fixture = validFixture(temp.resolve("target-ui-base-url-" + testCase.getKey()));
            fixture.artifactDocument("target-ui-journeys").withObject("details")
                    .put("targetBaseUrl", testCase.getValue());
            fixture.writeArtifact("target-ui-journeys");
            fixture.write();
            assertThatThrownBy(fixture::validate)
                    .as(testCase.getKey())
                    .hasMessageContaining("artifact.details.targetBaseUrl must be exactly "
                            + AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL);
        }
    }

    @Test
    void rejectsSelfDeclaredPassWithoutArtifactEvidence() throws Exception {
        Fixture fixture = validFixture(temp.resolve("self-declared"));
        fixture.artifacts().removeAll();
        fixture.write();

        assertThatThrownBy(fixture::validate)
                .isInstanceOf(AuditReleaseEvidenceValidator.AuditReleaseEvidenceValidationException.class)
                .hasMessageContaining("artifacts must not be empty");
    }

    @Test
    void repositoryTemplateCannotPassEvenWhenEveryDummyArtifactPathExists() throws Exception {
        Path source = Path.of("docs/audit/evidence/release-readiness.template.json")
                .toAbsolutePath().normalize();
        assertThat(source).isRegularFile();
        ObjectNode template = (ObjectNode) MAPPER.readTree(source.toFile());
        Path pack = temp.resolve("repository-template");
        Files.createDirectories(pack.resolve("artifacts"));
        for (int index = 0; index < template.withArray("artifacts").size(); index++) {
            ObjectNode artifact = (ObjectNode) template.withArray("artifacts").get(index);
            Path dummy = pack.resolve(artifact.path("path").asText()).normalize();
            Files.createDirectories(dummy.getParent());
            Files.writeString(dummy, "dummy evidence bytes", StandardCharsets.UTF_8);
        }
        Path manifest = pack.resolve("release-readiness.json");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(manifest.toFile(), template);

        assertThatThrownBy(() -> validator().validate(
                manifest,
                new AuditReleaseEvidenceValidator.ExpectedBindings(COMMIT_ID, BUILD_ID)
        ))
                .isInstanceOf(AuditReleaseEvidenceValidator.AuditReleaseEvidenceValidationException.class)
                .hasMessageContaining("placeholder or blank text is forbidden");
    }

    @Test
    void rejectsDuplicateJsonKeysUnknownFieldsAndRecursivePlaceholders() throws Exception {
        Fixture duplicate = validFixture(temp.resolve("duplicate-key"));
        String json = Files.readString(duplicate.write(), StandardCharsets.UTF_8);
        Files.writeString(duplicate.manifestPath(), json.replaceFirst(
                "\\{", "{\n  \"schemaVersion\" : 2,"), StandardCharsets.UTF_8);
        assertThatThrownBy(duplicate::validate)
                .hasMessageContaining("manifest JSON is not strict schema v2")
                .hasMessageContaining("Duplicate field");

        Fixture unknown = validFixture(temp.resolve("unknown-field"));
        unknown.root().put("selfDeclaredPass", true);
        unknown.write();
        assertThatThrownBy(unknown::validate)
                .hasMessageContaining("manifest JSON is not strict schema v2")
                .hasMessageContaining("Unrecognized field");

        Fixture placeholder = validFixture(temp.resolve("placeholder"));
        placeholder.root().withObject("signOffs").withObject("security")
                .put("owner", "replace-with-security-owner");
        placeholder.write();
        assertThatThrownBy(placeholder::validate)
                .hasMessageContaining("placeholder or blank text is forbidden")
                .hasMessageContaining("signOffs.security.owner");
    }

    @Test
    void rejectsCommitBuildFlywayAndCatalogMismatches() throws Exception {
        Map<String, Mutation> cases = new LinkedHashMap<>();
        cases.put("commit", new Mutation(
                fixture -> fixture.root().withObject("binding").put("commitId", "b".repeat(40)),
                "gate-supplied commit"));
        cases.put("build", new Mutation(
                fixture -> fixture.root().withObject("binding").put("buildId", "other-build-001"),
                "gate-supplied build"));
        cases.put("flyway", new Mutation(
                fixture -> fixture.root().withObject("binding").put("flywayHead", "V422"),
                "flywayHead must match V430"));
        cases.put("catalog", new Mutation(
                fixture -> fixture.root().withObject("binding").put("catalogSha256", "0".repeat(64)),
                "does not match the current Audit catalog"));

        for (Map.Entry<String, Mutation> testCase : cases.entrySet()) {
            Fixture fixture = validFixture(temp.resolve("binding-" + testCase.getKey()));
            testCase.getValue().change().accept(fixture);
            fixture.write();
            assertThatThrownBy(fixture::validate)
                    .as(testCase.getKey())
                    .hasMessageContaining(testCase.getValue().message());
        }
    }

    @Test
    void rejectsMissingWronglyTypedDuplicateAndTamperedArtifacts() throws Exception {
        Fixture missing = validFixture(temp.resolve("missing-ref"));
        missing.root().withObject("coverage").put("artifactId", "missing-coverage");
        missing.write();
        assertThatThrownBy(missing::validate).hasMessageContaining("references a missing artifact");

        Fixture wrongType = validFixture(temp.resolve("wrong-type"));
        wrongType.artifact("gate-g0").put("type", "PRIVACY_SCAN");
        wrongType.write();
        assertThatThrownBy(wrongType::validate).hasMessageContaining("evidenceType does not match artifact type");

        Fixture duplicate = validFixture(temp.resolve("duplicate-id"));
        duplicate.artifacts().add(duplicate.artifact("gate-g0").deepCopy());
        duplicate.write();
        assertThatThrownBy(duplicate::validate).hasMessageContaining("duplicate artifact id");

        Fixture tampered = validFixture(temp.resolve("tampered"));
        Path manifest = tampered.write();
        Files.writeString(manifest.getParent().resolve(tampered.artifact("privacy-scan").path("path").asText()),
                "tampered-after-manifest-hash", StandardCharsets.UTF_8);
        assertThatThrownBy(tampered::validate).hasMessageContaining("sha256 does not match file bytes");
    }

    @Test
    void rejectsIncompletePrivacyDrillsSignOffsAndObservation() throws Exception {
        Map<String, Mutation> cases = new LinkedHashMap<>();
        cases.put("missing-privacy-findings", new Mutation(
                fixture -> fixture.root().withObject("privacyScan").remove("findings"),
                "privacyScan.findings is required"));
        cases.put("privacy-surface", new Mutation(fixture -> {
            ArrayNode surfaces = (ArrayNode) fixture.root().withObject("privacyScan").path("surfaces");
            surfaces.remove(surfaces.size() - 1);
        }, "privacyScan.surfaces must contain exactly"));
        cases.put("privacy-findings", new Mutation(
                fixture -> fixture.root().withObject("privacyScan").put("findings", 1),
                "privacyScan.findings must be zero"));
        cases.put("missing-drill", new Mutation(
                fixture -> fixture.root().withObject("drills").remove("suspectedTampering"),
                "drills.suspectedTampering is required"));
        cases.put("rollback-delete", new Mutation(
                fixture -> fixture.root().withObject("drills").withObject("rollbackReplay")
                        .put("canonicalEvidenceDeleted", true),
                "canonicalEvidenceDeleted must be false"));
        cases.put("missing-rollback-delete-claim", new Mutation(
                fixture -> fixture.root().withObject("drills").withObject("rollbackReplay")
                        .remove("canonicalEvidenceDeleted"),
                "canonicalEvidenceDeleted is required"));
        cases.put("future-signoff", new Mutation(
                fixture -> fixture.root().withObject("signOffs").withObject("product")
                        .put("decidedAt", GENERATED_AT.plusSeconds(1).toString()),
                "decidedAt is after binding.generatedAt"));
        cases.put("short-observation", new Mutation(
                fixture -> fixture.root().withObject("observation")
                        .put("startedAt", GENERATED_AT.minusSeconds(23 * 3600L).toString()),
                "observation duration is shorter"));

        for (Map.Entry<String, Mutation> testCase : cases.entrySet()) {
            Fixture fixture = validFixture(temp.resolve("semantic-" + testCase.getKey()));
            testCase.getValue().change().accept(fixture);
            fixture.write();
            assertThatThrownBy(fixture::validate)
                    .as(testCase.getKey())
                    .hasMessageContaining(testCase.getValue().message());
        }
    }

    @Test
    void rejectsGenericHashedEvidenceAndInnerBindingSubstitution() throws Exception {
        Fixture generic = validFixture(temp.resolve("generic-artifact"));
        generic.writeRawArtifact("gate-g0", MAPPER.writeValueAsString(Map.of(
                "artifactId", "gate-g0",
                "type", "GATE_RESULT",
                "subject", "G0",
                "commitId", COMMIT_ID,
                "buildId", BUILD_ID,
                "status", "PASS"
        )));
        generic.write();
        assertThatThrownBy(generic::validate)
                .hasMessageContaining("artifact JSON is not strict schema v1");

        Fixture innerCommit = validFixture(temp.resolve("inner-commit"));
        innerCommit.artifactDocument("gate-g0").put("commitId", "b".repeat(40));
        innerCommit.writeArtifact("gate-g0");
        innerCommit.write();
        assertThatThrownBy(innerCommit::validate)
                .hasMessageContaining("artifact.commitId does not match gate-supplied commit");

        Fixture innerBuild = validFixture(temp.resolve("inner-build"));
        innerBuild.artifactDocument("gate-g0").put("buildId", "different-ci-build-001");
        innerBuild.writeArtifact("gate-g0");
        innerBuild.write();
        assertThatThrownBy(innerBuild::validate)
                .hasMessageContaining("artifact.buildId does not match gate-supplied build");
    }

    @Test
    void rejectsUnknownDuplicatePlaceholderAndSensitiveArtifactContent() throws Exception {
        Fixture unknown = validFixture(temp.resolve("artifact-unknown"));
        unknown.artifactDocument("gate-g0").put("selfDeclaredPass", true);
        unknown.writeArtifact("gate-g0");
        unknown.write();
        assertThatThrownBy(unknown::validate)
                .hasMessageContaining("artifact JSON is not strict schema v1")
                .hasMessageContaining("Unrecognized field");

        Fixture duplicate = validFixture(temp.resolve("artifact-duplicate"));
        Path duplicatePath = duplicate.manifestPath().getParent().resolve(
                duplicate.artifact("gate-g0").path("path").asText());
        String duplicateJson = Files.readString(duplicatePath, StandardCharsets.UTF_8)
                .replaceFirst("\\{", "{\"schemaVersion\":1,");
        duplicate.writeRawArtifact("gate-g0", duplicateJson);
        duplicate.write();
        assertThatThrownBy(duplicate::validate)
                .hasMessageContaining("artifact JSON is not strict schema v1")
                .hasMessageContaining("Duplicate field");

        Fixture placeholder = validFixture(temp.resolve("artifact-placeholder"));
        placeholder.artifactDocument("gate-g0").withObject("details").put("approvedBy", "pending");
        placeholder.writeArtifact("gate-g0");
        placeholder.write();
        assertThatThrownBy(placeholder::validate)
                .hasMessageContaining("placeholder or blank text is forbidden");

        Fixture sensitive = validFixture(temp.resolve("artifact-sensitive"));
        sensitive.artifactDocument("drill-migration-upgrade")
                .withObject("details").withObject("safeInputs").put("requestId", "request-123");
        sensitive.writeArtifact("drill-migration-upgrade");
        sensitive.write();
        assertThatThrownBy(sensitive::validate)
                .hasMessageContaining("sensitive or high-cardinality field is forbidden")
                .hasMessageContaining("requestId");
    }

    @Test
    void rejectsSemanticallyValidArtifactClaimsThatContradictManifest() throws Exception {
        Fixture coverage = validFixture(temp.resolve("artifact-coverage-contradiction"));
        coverage.root().withObject("coverage").put("expected", 42).put("actual", 42);
        coverage.write();
        assertThatThrownBy(coverage::validate)
                .hasMessageContaining("coverage.expected does not match its artifact");

        Fixture signOff = validFixture(temp.resolve("artifact-signoff-contradiction"));
        signOff.artifactDocument("signoff-product").withObject("details")
                .put("owner", "Different Product Owner");
        signOff.writeArtifact("signoff-product");
        signOff.write();
        assertThatThrownBy(signOff::validate)
                .hasMessageContaining("signOffs.product.owner does not match its artifact");

        Fixture drill = validFixture(temp.resolve("artifact-drill-contradiction"));
        drill.artifactDocument("drill-migration-upgrade").withObject("details")
                .put("startedAt", "2026-07-20T07:50:00Z");
        drill.writeArtifact("drill-migration-upgrade");
        drill.write();
        assertThatThrownBy(drill::validate)
                .hasMessageContaining("drills.migrationUpgrade.startedAt does not match its artifact");

        Fixture targetUi = validFixture(temp.resolve("artifact-target-ui-contradiction"));
        targetUi.root().withObject("targetUiJourneys").put("startedAt", "2026-07-20T07:45:00Z");
        targetUi.write();
        assertThatThrownBy(targetUi::validate)
                .hasMessageContaining("targetUiJourneys.startedAt does not match its artifact");

        Fixture accessibility = validFixture(temp.resolve("artifact-accessibility-contradiction"));
        accessibility.root().withObject("accessibilityReview")
                .put("startedAt", "2026-07-20T07:45:00Z");
        accessibility.write();
        assertThatThrownBy(accessibility::validate)
                .hasMessageContaining("accessibilityReview.startedAt does not match its artifact");

        Fixture observation = validFixture(temp.resolve("artifact-observation-contradiction"));
        observation.artifactDocument("observation-report").withObject("details")
                .put("startedAt", "2026-07-19T10:30:00Z");
        observation.writeArtifact("observation-report");
        observation.write();
        assertThatThrownBy(observation::validate)
                .hasMessageContaining("observation.startedAt does not match its artifact");
    }

    @Test
    void requiredBackfillMustBindCleanAggregateReconciliationEvidence() throws Exception {
        Fixture valid = validFixture(temp.resolve("artifact-backfill-bound"));
        ObjectNode validDetails = valid.artifactDocument("migration-retention")
                .withObject("details");
        validDetails.put("backfillRequired", true);
        validDetails.put("backfillApproved", true);
        validDetails.put("backfillCompleted", true);
        validDetails.put("backfillEvidenceSha256", "b".repeat(64));
        validDetails.put("backfillExpectedEvents", 2);
        validDetails.put("backfillActualEvents", 2);
        validDetails.put("backfillMissingEvents", 0);
        valid.writeArtifact("migration-retention");
        valid.write();
        assertThat(valid.validate().artifactCount()).isEqualTo(27);

        Fixture missingDigest = validFixture(temp.resolve("artifact-backfill-no-digest"));
        ObjectNode missingDetails = missingDigest.artifactDocument("migration-retention")
                .withObject("details");
        missingDetails.put("backfillRequired", true);
        missingDetails.put("backfillApproved", true);
        missingDetails.put("backfillCompleted", true);
        missingDetails.putNull("backfillEvidenceSha256");
        missingDigest.writeArtifact("migration-retention");
        missingDigest.write();
        assertThatThrownBy(missingDigest::validate)
                .hasMessageContaining("must bind a valid reconciliation evidence SHA-256");

        Fixture mismatch = validFixture(temp.resolve("artifact-backfill-mismatch"));
        ObjectNode mismatchDetails = mismatch.artifactDocument("migration-retention")
                .withObject("details");
        mismatchDetails.put("backfillRequired", true);
        mismatchDetails.put("backfillApproved", true);
        mismatchDetails.put("backfillCompleted", true);
        mismatchDetails.put("backfillEvidenceSha256", "c".repeat(64));
        mismatchDetails.put("backfillExpectedEvents", 2);
        mismatchDetails.put("backfillActualEvents", 1);
        mismatchDetails.put("backfillMissingEvents", 1);
        mismatch.writeArtifact("migration-retention");
        mismatch.write();
        assertThatThrownBy(mismatch::validate)
                .hasMessageContaining("expected/actual must reconcile with zero missing events");
    }

    @Test
    void rejectsStageManifestAndTypeSpecificArtifactEnvironment() throws Exception {
        Fixture stageManifest = validFixture(temp.resolve("stage-manifest"));
        stageManifest.root().put("environment", "STAGE");
        stageManifest.write();
        assertThatThrownBy(stageManifest::validate)
                .hasMessageContaining("environment must be PRODUCTION for final release evidence");

        Fixture stageFeatureFlag = validFixture(temp.resolve("stage-feature-flag"));
        stageFeatureFlag.artifactDocument("export-off").put("environment", "STAGE");
        stageFeatureFlag.writeArtifact("export-off");
        stageFeatureFlag.write();
        assertThatThrownBy(stageFeatureFlag::validate)
                .hasMessageContaining("artifact.environment is not allowed for FEATURE_FLAG_STATE");
    }

    @Test
    void rejectsInvalidSemanticsForEveryArtifactFamily() throws Exception {
        assertArtifactMutationRejected(
                "gate-criteria", "gate-g0",
                details -> details.put("criteriaPassed", 9),
                "criteriaPassed must equal criteriaTotal");
        assertArtifactMutationRejected(
                "feature-enabled", "export-off",
                details -> details.put("enabled", true),
                "enabled must be false");
        assertArtifactMutationRejected(
                "coverage-event-types", "producer-coverage",
                details -> details.put("eventTypes", 42),
                "eventTypes must equal the canonical event catalog");
        assertArtifactMutationRejected(
                "coverage-source-classes", "producer-coverage",
                details -> details.put("sourceClasses", 11),
                "sourceClasses must cover all runtime source classes");
        assertArtifactMutationRejected(
                "privacy-findings", "privacy-scan",
                details -> details.put("findings", 1),
                "artifact.details.findings must be zero");
        assertArtifactMutationRejected(
                "performance-synthetic", "performance-report",
                details -> details.put("synthetic", true),
                "synthetic must be false");
        assertArtifactMutationRejected(
                "migration-restore", "migration-retention",
                details -> details.put("restorePassed", false),
                "restorePassed must be true");
        assertArtifactMutationRejected(
                "target-ui-missing-action", "target-ui-journeys",
                details -> {
                    ObjectNode journey = (ObjectNode) details.withArray("journeys").get(0);
                    ObjectNode execution = (ObjectNode) journey.withArray("executions").get(0);
                    execution.withArray("actions").remove(3);
                },
                "actions must contain LIST, DETAIL, RELATED and DEEP_LINK exactly once");
        assertArtifactMutationRejected(
                "target-ui-duplicate-role", "target-ui-journeys",
                details -> {
                    ObjectNode journey = (ObjectNode) details.withArray("journeys").get(0);
                    ((ObjectNode) journey.withArray("executions").get(1)).put("role", "PRODUCT");
                },
                "executions contains duplicate role PRODUCT");
        assertArtifactMutationRejected(
                "target-ui-identifiers", "target-ui-journeys",
                details -> details.put("containsIdentifiers", true),
                "containsIdentifiers must be false");
        assertArtifactMutationRejected(
                "target-ui-duplicate-owner", "target-ui-journeys",
                details -> ((ObjectNode) details.withArray("operators").get(1))
                        .put("owner", "Product Release Owner"),
                "must contain two distinct named owners");
        assertArtifactMutationRejected(
                "accessibility-missing-screen-reader-check", "accessibility-review",
                details -> {
                    ObjectNode state = (ObjectNode) details.withArray("states").get(0);
                    ObjectNode execution = (ObjectNode) state.withArray("executions").get(1);
                    execution.withArray("checks").remove(3);
                },
                "checks does not match the required SCREEN_READER checks");
        assertArtifactMutationRejected(
                "accessibility-duplicate-mode", "accessibility-review",
                details -> {
                    ObjectNode state = (ObjectNode) details.withArray("states").get(0);
                    ((ObjectNode) state.withArray("executions").get(1)).put("mode", "KEYBOARD");
                },
                "executions contains duplicate mode KEYBOARD");
        assertArtifactMutationRejected(
                "accessibility-reviewer-authenticity", "accessibility-review",
                details -> details.withObject("reviewer").put("authenticityVerifiedExternally", false),
                "reviewer.authenticityVerifiedExternally must be true");
        assertArtifactMutationRejected(
                "signoff-authenticity", "signoff-security",
                details -> details.put("authenticityVerifiedExternally", false),
                "authenticityVerifiedExternally must be true");
        assertArtifactMutationRejected(
                "drill-aggregate", "drill-backup-restore",
                details -> details.withObject("actualAggregateResult").put("outcome", "MISMATCHED"),
                "actualAggregateResult does not satisfy expectedAggregateResult");
        assertArtifactMutationRejected(
                "rollback-replay", "drill-rollback-replay",
                details -> details.withObject("replay").put("replayCountDelta", 0),
                "replayCountDelta must be one");
        assertArtifactMutationRejected(
                "rollback-database-delta", "drill-rollback-replay",
                details -> details.withObject("afterRollback").put("totalReplayCount", 7),
                "database-wide replay count delta must be one");
        assertArtifactMutationRejected(
                "rollback-evidence-hash", "drill-rollback-replay",
                details -> details.withObject("databaseEvidence").put("querySha256", "self-reported"),
                "querySha256 must be lowercase SHA-256");
        assertArtifactMutationRejected(
                "observation-alert", "observation-report",
                details -> details.put("blockingAlerts", 1),
                "blockingAlerts must be zero");
    }

    @Test
    void repositorySchemasAndOperatorTemplatesDeclareTheTypedEnvelope() throws Exception {
        ObjectNode manifestSchema = (ObjectNode) MAPPER.readTree(Path.of(
                "docs/audit/evidence/release-readiness.schema.json").toFile());
        assertThat(manifestSchema.withObject("properties").withObject("environment").path("const").asText())
                .isEqualTo("PRODUCTION");

        ObjectNode artifactSchema = (ObjectNode) MAPPER.readTree(Path.of(
                "docs/audit/evidence/release-artifact.schema.json").toFile());
        assertThat(artifactSchema.withArray("oneOf")).hasSize(13);
        assertThat(artifactSchema.withObject("$defs").withObject("sha256").path("pattern").asText())
                .isEqualTo("^[0-9a-f]{64}$");
        assertThat(artifactSchema.withObject("$defs").withObject("base").withArray("required"))
                .extracting(node -> node.asText())
                .containsExactlyInAnyOrder(
                        "schemaVersion", "evidenceType", "artifactId", "artifactType", "subject",
                        "environment", "commitId", "buildId", "producedAt", "status", "details");
        ObjectNode targetUiDetailsSchema = artifactSchema.withObject("$defs")
                .withObject("targetUiJourneyDetails");
        assertThat(targetUiDetailsSchema.withArray("required"))
                .extracting(node -> node.asText())
                .containsExactly("targetBaseUrl");
        assertThat(targetUiDetailsSchema.withObject("properties").withObject("targetBaseUrl")
                .path("const").asText())
                .isEqualTo(AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL);

        for (String template : new String[]{
                "drill-result.template.json", "rollback-replay.template.json",
                "target-ui-journeys.template.json", "accessibility-review.template.json"
        }) {
            ObjectNode document = (ObjectNode) MAPPER.readTree(Path.of(
                    "docs/audit/evidence", template).toFile());
            assertThat(document.has("artifactId")).as(template).isTrue();
            assertThat(document.has("artifactType")).as(template).isTrue();
            assertThat(document.has("commitId")).as(template).isTrue();
            assertThat(document.has("producedAt")).as(template).isTrue();
            assertThat(document.path("details").isObject()).as(template).isTrue();
        }
        ObjectNode targetUiTemplate = (ObjectNode) MAPPER.readTree(Path.of(
                "docs/audit/evidence/target-ui-journeys.template.json").toFile());
        assertThat(targetUiTemplate.withObject("details").path("targetBaseUrl").asText())
                .isEqualTo(AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL);
    }

    @Test
    void rejectsFutureManifestAndOversizedManifestBeforeSemanticClaims() throws Exception {
        Fixture future = validFixture(temp.resolve("future"));
        future.root().withObject("binding").put("generatedAt", OBSERVED_NOW.plusSeconds(301).toString());
        future.write();
        assertThatThrownBy(future::validate).hasMessageContaining("later than observedNow + 5 minutes");

        Fixture oversized = validFixture(temp.resolve("oversized-manifest"));
        oversized.write();
        String padding = "x".repeat(1024);
        Files.writeString(oversized.manifestPath(), "{\"padding\":\"" + padding + "\"}",
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> oversized.validate(1024, 1024 * 1024))
                .hasMessageContaining("manifest size must be between");
    }

    @Test
    void rejectsTraversalAndOversizedArtifactBeforeHashing() throws Exception {
        Fixture traversal = validFixture(temp.resolve("traversal"));
        traversal.artifact("gate-g0").put("path", "../outside.json");
        traversal.write();
        assertThatThrownBy(traversal::validate).hasMessageContaining("parent traversal");

        Fixture oversized = validFixture(temp.resolve("oversized-artifact"));
        Path artifact = oversized.manifestPath().getParent().resolve(
                oversized.artifact("gate-g0").path("path").asText());
        try (SeekableByteChannel channel = Files.newByteChannel(artifact,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            channel.position(128);
            channel.write(ByteBuffer.wrap(new byte[]{1}));
        }
        oversized.artifact("gate-g0").put("sha256", "0".repeat(64));
        oversized.writeManifestOnly();
        assertThatThrownBy(() -> oversized.validate(1024 * 1024, 128))
                .hasMessageContaining("exceeds the 128 byte structured-artifact limit");
    }

    @Test
    void rejectsSymlinkArtifactEscapeWhenPlatformPermitsSymlinks() throws Exception {
        Fixture fixture = validFixture(temp.resolve("symlink"));
        Path evidenceRoot = fixture.manifestPath().getParent();
        Path outside = temp.resolve("outside-symlink-evidence.json");
        Files.writeString(outside, "outside", StandardCharsets.UTF_8);
        Path link = evidenceRoot.resolve("artifacts/symlink-evidence.json");
        try {
            Files.createSymbolicLink(link, outside.toAbsolutePath());
        } catch (IOException | UnsupportedOperationException | SecurityException error) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + error.getMessage());
        }
        ObjectNode artifact = fixture.artifact("gate-g0");
        artifact.put("path", "artifacts/symlink-evidence.json");
        artifact.put("sha256", sha256(outside));
        fixture.writeManifestOnly();

        assertThatThrownBy(fixture::validate).hasMessageContaining("must not use symbolic links");
    }

    @Test
    void rejectsTwoArtifactEntriesThatResolveToHardLinksOfTheSameFile() throws Exception {
        Fixture fixture = validFixture(temp.resolve("hardlink"));
        Path evidenceRoot = fixture.manifestPath().getParent();
        Path original = evidenceRoot.resolve(fixture.artifact("gate-g0").path("path").asText());
        Path alias = evidenceRoot.resolve("artifacts/gate-g1-hardlink.json");
        try {
            Files.createLink(alias, original);
        } catch (IOException | UnsupportedOperationException | SecurityException error) {
            Assumptions.assumeTrue(false, "hard links are unavailable: " + error.getMessage());
        }
        fixture.artifact("gate-g1").put("path", "artifacts/gate-g1-hardlink.json");
        fixture.artifact("gate-g1").put("sha256", sha256(original));
        fixture.writeManifestOnly();

        assertThatThrownBy(fixture::validate)
                .hasMessageContaining("multiple artifact entries reference the same file");
    }

    private static Fixture validFixture(Path directory) throws Exception {
        Files.createDirectories(directory.resolve("artifacts"));
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schemaVersion", 2);
        root.put("evidenceType", "AUDIT_RELEASE_READINESS");
        root.put("environment", "PRODUCTION");
        ObjectNode binding = root.putObject("binding");
        binding.put("commitId", COMMIT_ID);
        binding.put("buildId", BUILD_ID);
        binding.put("flywayHead", "V430");
        binding.put("catalogVersion", "audit-catalog-v1");
        binding.put("catalogSha256", AuditReleaseEvidenceValidator.currentCatalogSha256());
        binding.put("generatedAt", GENERATED_AT.toString());

        ArrayNode artifacts = root.putArray("artifacts");
        Fixture fixture = new Fixture(directory.resolve("release-readiness.json"), root, artifacts);

        ObjectNode gates = root.putObject("gates");
        for (int index = 0; index <= 6; index++) {
            String gate = "G" + index;
            String id = "gate-g" + index;
            fixture.addArtifact(id, "GATE_RESULT", gate);
            gates.set(gate, status("PASS", id));
        }
        fixture.addArtifact("export-off", "FEATURE_FLAG_STATE", "EXPORT");
        gates.set("EXPORT", status("OFF", "export-off"));

        fixture.addArtifact("producer-coverage", "PRODUCER_COVERAGE", "P0_RUNTIME");
        ObjectNode coverage = root.putObject("coverage");
        coverage.put("expected", 44);
        coverage.put("actual", 44);
        coverage.put("ratio", 1.0d);
        coverage.put("reconciliationHealthy", true);
        coverage.put("artifactId", "producer-coverage");

        fixture.addArtifact("privacy-scan", "PRIVACY_SCAN", "ALL_SURFACES");
        ObjectNode privacy = root.putObject("privacyScan");
        privacy.put("status", "PASSED");
        privacy.put("findings", 0);
        privacy.putArray("surfaces").add("DB").add("API").add("LOGS")
                .add("METRICS").add("BROWSER").add("EXPORT");
        privacy.put("artifactId", "privacy-scan");

        fixture.addArtifact("target-ui-journeys", "TARGET_UI_JOURNEYS", "INV-006");
        ObjectNode targetUiJourneys = root.putObject("targetUiJourneys");
        targetUiJourneys.put("status", "PASSED");
        targetUiJourneys.put("startedAt", "2026-07-20T08:00:00Z");
        targetUiJourneys.put("finishedAt", "2026-07-20T09:00:00Z");
        targetUiJourneys.put("artifactId", "target-ui-journeys");

        fixture.addArtifact("accessibility-review", "ACCESSIBILITY_REVIEW", "AUD-GATE-5-04");
        ObjectNode accessibilityReview = root.putObject("accessibilityReview");
        accessibilityReview.put("status", "PASSED");
        accessibilityReview.put("startedAt", "2026-07-20T08:00:00Z");
        accessibilityReview.put("finishedAt", "2026-07-20T09:00:00Z");
        accessibilityReview.put("artifactId", "accessibility-review");

        fixture.addArtifact("performance-report", "PERFORMANCE_REPORT", "APPROVED_PROFILE");
        root.set("performance", status("PASSED", "performance-report"));
        fixture.addArtifact("migration-retention", "MIGRATION_BACKFILL_RETENTION", "RELEASE_SCOPE");
        root.set("migrationBackfillRetention", status("PASSED", "migration-retention"));
        root.putArray("releaseBlockers");

        ObjectNode signOffs = root.putObject("signOffs");
        addSignOff(fixture, signOffs, "product", "Product Owner");
        addSignOff(fixture, signOffs, "security", "Security Owner");
        addSignOff(fixture, signOffs, "privacy", "Privacy Owner");
        addSignOff(fixture, signOffs, "operations", "Operations Owner");

        ObjectNode drills = root.putObject("drills");
        addDrill(fixture, drills, "migrationUpgrade");
        addDrill(fixture, drills, "backfillReconciliation");
        addDrill(fixture, drills, "retentionPurge");
        addDrill(fixture, drills, "backupRestore");
        addDrill(fixture, drills, "failedExportCleanup");
        addDrill(fixture, drills, "alertFiringRecovery");
        String rollbackId = "drill-rollback-replay";
        fixture.addArtifact(rollbackId, "ROLLBACK_DRILL", "rollbackReplay");
        ObjectNode rollback = drill(rollbackId);
        rollback.put("canonicalEvidenceDeleted", false);
        rollback.put("reconciliationHealthy", true);
        drills.set("rollbackReplay", rollback);
        addDrill(fixture, drills, "suspectedTampering");

        fixture.addArtifact("observation-report", "OBSERVATION_REPORT", "POST_RELEASE");
        ObjectNode observation = root.putObject("observation");
        observation.put("status", "COMPLETE");
        observation.put("startedAt", "2026-07-19T10:45:00Z");
        observation.put("finishedAt", "2026-07-20T11:45:00Z");
        observation.put("minimumHours", 24);
        observation.put("artifactId", "observation-report");

        fixture.write();
        return fixture;
    }

    private static AuditReleaseEvidenceValidator validator() {
        return new AuditReleaseEvidenceValidator(Clock.fixed(OBSERVED_NOW, ZoneOffset.UTC));
    }

    private void assertArtifactMutationRejected(
            String caseName,
            String artifactId,
            Consumer<ObjectNode> mutation,
            String message
    ) throws Exception {
        Fixture fixture = validFixture(temp.resolve("artifact-semantic-" + caseName));
        ObjectNode details = fixture.artifactDocument(artifactId).withObject("details");
        mutation.accept(details);
        fixture.writeArtifact(artifactId);
        fixture.write();
        assertThatThrownBy(fixture::validate).as(caseName).hasMessageContaining(message);
    }

    private static void addSignOff(Fixture fixture, ObjectNode signOffs, String ownerType, String owner)
            throws Exception {
        String id = "signoff-" + ownerType;
        fixture.addArtifact(id, "SIGN_OFF", ownerType);
        ObjectNode signOff = signOffs.putObject(ownerType);
        signOff.put("status", "APPROVED");
        signOff.put("owner", owner);
        signOff.put("decidedAt", "2026-07-20T10:00:00Z");
        signOff.put("artifactId", id);
    }

    private static void addDrill(Fixture fixture, ObjectNode drills, String name) throws Exception {
        String id = "drill-" + camelToKebab(name);
        fixture.addArtifact(id, "OPERATIONAL_DRILL", name);
        drills.set(name, drill(id));
    }

    private static ObjectNode status(String status, String artifactId) {
        ObjectNode value = MAPPER.createObjectNode();
        value.put("status", status);
        value.put("artifactId", artifactId);
        return value;
    }

    private static ObjectNode drill(String artifactId) {
        ObjectNode value = status("PASSED", artifactId);
        value.put("startedAt", "2026-07-20T08:00:00Z");
        value.put("finishedAt", "2026-07-20T09:00:00Z");
        return value;
    }

    private static String camelToKebab(String value) {
        return value.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }

    private static String sha256(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }

    private record Mutation(Consumer<Fixture> change, String message) {
    }

    private static final class Fixture {
        private final Path manifestPath;
        private final ObjectNode root;
        private final ArrayNode artifacts;
        private final Map<String, ObjectNode> artifactDocuments = new LinkedHashMap<>();

        private Fixture(Path manifestPath, ObjectNode root, ArrayNode artifacts) {
            this.manifestPath = manifestPath;
            this.root = root;
            this.artifacts = artifacts;
        }

        Path write() throws IOException {
            for (int index = 0; index < artifacts.size(); index++) {
                ObjectNode artifact = (ObjectNode) artifacts.get(index);
                Path path = manifestPath.getParent().resolve(artifact.path("path").asText());
                if (Files.isRegularFile(path) && !Files.isSymbolicLink(path)
                        && Files.size(path) <= AuditReleaseEvidenceValidator.MAX_ARTIFACT_BYTES) {
                    artifact.put("sha256", sha256Unchecked(path));
                }
            }
            return writeManifestOnly();
        }

        Path writeManifestOnly() throws IOException {
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(manifestPath.toFile(), root);
            return manifestPath;
        }

        void addArtifact(String id, String type, String subject) throws Exception {
            Path path = manifestPath.getParent().resolve("artifacts").resolve(id + ".json");
            ObjectNode document = artifactDocument(id, type, subject);
            artifactDocuments.put(id, document);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), document);
            ObjectNode artifact = artifacts.addObject();
            artifact.put("id", id);
            artifact.put("type", type);
            artifact.put("subject", subject);
            artifact.put("path", "artifacts/" + id + ".json");
            artifact.put("sha256", sha256(path));
            artifact.put("producedAt", ARTIFACT_PRODUCED_AT.toString());
            artifact.put("commitId", COMMIT_ID);
            artifact.put("buildId", BUILD_ID);
        }

        AuditReleaseEvidenceValidator.ValidationSummary validate() {
            return validate(
                    AuditReleaseEvidenceValidator.MAX_MANIFEST_BYTES,
                    AuditReleaseEvidenceValidator.MAX_ARTIFACT_BYTES
            );
        }

        AuditReleaseEvidenceValidator.ValidationSummary validate(long maxManifestBytes, long maxArtifactBytes) {
            return new AuditReleaseEvidenceValidator(
                    Clock.fixed(OBSERVED_NOW, ZoneOffset.UTC), maxManifestBytes, maxArtifactBytes).validate(
                    manifestPath,
                    new AuditReleaseEvidenceValidator.ExpectedBindings(COMMIT_ID, BUILD_ID)
            );
        }

        ObjectNode artifact(String id) {
            for (int index = 0; index < artifacts.size(); index++) {
                ObjectNode artifact = (ObjectNode) artifacts.get(index);
                if (id.equals(artifact.path("id").asText())) {
                    return artifact;
                }
            }
            throw new IllegalArgumentException("missing fixture artifact " + id);
        }

        ObjectNode artifactDocument(String id) {
            ObjectNode document = artifactDocuments.get(id);
            if (document == null) {
                throw new IllegalArgumentException("missing fixture artifact document " + id);
            }
            return document;
        }

        void writeArtifact(String id) throws IOException {
            ObjectNode entry = artifact(id);
            Path path = manifestPath.getParent().resolve(entry.path("path").asText());
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), artifactDocument(id));
        }

        void writeRawArtifact(String id, String content) throws IOException {
            ObjectNode entry = artifact(id);
            Path path = manifestPath.getParent().resolve(entry.path("path").asText());
            Files.writeString(path, content, StandardCharsets.UTF_8);
        }

        private static ObjectNode artifactDocument(String id, String type, String subject) {
            ObjectNode document = MAPPER.createObjectNode();
            document.put("schemaVersion", 1);
            document.put("evidenceType", evidenceType(type));
            document.put("artifactId", id);
            document.put("artifactType", type);
            document.put("subject", subject);
            document.put("environment", environment(type));
            document.put("commitId", COMMIT_ID);
            document.put("buildId", BUILD_ID);
            document.put("producedAt", ARTIFACT_PRODUCED_AT.toString());
            document.put("status", artifactStatus(type));
            document.set("details", artifactDetails(type, subject));
            return document;
        }

        private static String evidenceType(String type) {
            return switch (type) {
                case "GATE_RESULT" -> "AUDIT_GATE_RESULT";
                case "EXPORT_GATE_RESULT" -> "AUDIT_EXPORT_GATE_RESULT";
                case "FEATURE_FLAG_STATE" -> "AUDIT_FEATURE_FLAG_STATE";
                case "PRODUCER_COVERAGE" -> "AUDIT_PRODUCER_COVERAGE";
                case "PRIVACY_SCAN" -> "AUDIT_PRIVACY_SCAN";
                case "PERFORMANCE_REPORT" -> "AUDIT_PERFORMANCE_REPORT";
                case "MIGRATION_BACKFILL_RETENTION" -> "AUDIT_MIGRATION_BACKFILL_RETENTION";
                case "TARGET_UI_JOURNEYS" -> "AUDIT_TARGET_UI_JOURNEYS";
                case "ACCESSIBILITY_REVIEW" -> "AUDIT_ACCESSIBILITY_REVIEW";
                case "SIGN_OFF" -> "AUDIT_SIGN_OFF";
                case "OPERATIONAL_DRILL" -> "AUDIT_OPERATIONAL_DRILL";
                case "ROLLBACK_DRILL" -> "AUDIT_ROLLBACK_REPLAY_DRILL";
                case "OBSERVATION_REPORT" -> "AUDIT_OBSERVATION_REPORT";
                default -> throw new IllegalArgumentException("unsupported artifact type " + type);
            };
        }

        private static String environment(String type) {
            return switch (type) {
                case "GATE_RESULT", "EXPORT_GATE_RESULT", "PERFORMANCE_REPORT", "OPERATIONAL_DRILL",
                        "ROLLBACK_DRILL", "TARGET_UI_JOURNEYS", "ACCESSIBILITY_REVIEW" -> "STAGE";
                default -> "PRODUCTION";
            };
        }

        private static String artifactStatus(String type) {
            return switch (type) {
                case "GATE_RESULT", "EXPORT_GATE_RESULT" -> "PASS";
                case "FEATURE_FLAG_STATE" -> "OFF";
                case "SIGN_OFF" -> "APPROVED";
                case "OBSERVATION_REPORT" -> "COMPLETE";
                default -> "PASSED";
            };
        }

        private static ObjectNode artifactDetails(String type, String subject) {
            return switch (type) {
                case "GATE_RESULT", "EXPORT_GATE_RESULT" -> gateDetails(subject);
                case "FEATURE_FLAG_STATE" -> featureFlagDetails();
                case "PRODUCER_COVERAGE" -> coverageDetails();
                case "PRIVACY_SCAN" -> privacyDetails();
                case "PERFORMANCE_REPORT" -> performanceDetails();
                case "MIGRATION_BACKFILL_RETENTION" -> migrationDetails();
                case "TARGET_UI_JOURNEYS" -> targetUiJourneyDetails();
                case "ACCESSIBILITY_REVIEW" -> accessibilityReviewDetails();
                case "SIGN_OFF" -> signOffDetails(subject);
                case "OPERATIONAL_DRILL" -> drillDetails(subject);
                case "ROLLBACK_DRILL" -> rollbackDetails();
                case "OBSERVATION_REPORT" -> observationDetails();
                default -> throw new IllegalArgumentException("unsupported artifact type " + type);
            };
        }

        private static ObjectNode gateDetails(String subject) {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("criteriaTotal", 10);
            details.put("criteriaPassed", 10);
            details.put("blockingFindings", 0);
            details.put("approvedBy", "Audit CI release gate");
            details.put("approvedAt", "2026-07-20T09:10:00Z");
            details.put("decisionReference", "ci://audit/release-gates/" + subject.toLowerCase());
            return details;
        }

        private static ObjectNode featureFlagDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("flag", "APP_AUDIT_EXPORT_ENABLED");
            details.put("enabled", false);
            details.put("observedAt", "2026-07-20T11:40:00Z");
            details.put("source", "RUNTIME_ACTUATOR");
            return details;
        }

        private static ObjectNode coverageDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("expected", 44);
            details.put("actual", 44);
            details.put("ratio", 1.0d);
            details.put("reconciliationHealthy", true);
            details.put("windowStartedAt", "2026-07-20T10:00:00Z");
            details.put("windowFinishedAt", "2026-07-20T11:00:00Z");
            details.put("matureExpectations", true);
            details.put("violations", 0);
            details.put("eventTypes", 58);
            details.put("sourceClasses", 12);
            return details;
        }

        private static ObjectNode privacyDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("findings", 0);
            details.putArray("surfaces").add("DB").add("API").add("LOGS")
                    .add("METRICS").add("BROWSER").add("EXPORT");
            details.put("scanStartedAt", "2026-07-20T09:00:00Z");
            details.put("scanFinishedAt", "2026-07-20T10:00:00Z");
            details.put("corpusVersion", "audit-privacy-corpus-v1");
            details.put("scanner", "Audit privacy scanner");
            return details;
        }

        private static ObjectNode performanceDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("profileId", "audit-production-like-v1");
            details.put("approvedBy", "Performance Owner");
            details.put("approvedAt", "2026-07-20T08:10:00Z");
            details.put("datasetRows", 100000);
            details.put("startedAt", "2026-07-20T07:00:00Z");
            details.put("finishedAt", "2026-07-20T08:00:00Z");
            details.put("synthetic", false);
            details.put("productionLike", true);
            details.put("budgetsMet", true);
            details.put("blockingRegressions", 0);
            return details;
        }

        private static ObjectNode migrationDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("flywayHead", "V430");
            details.put("upgradePassed", true);
            details.put("backfillRequired", false);
            details.put("backfillApproved", false);
             details.put("backfillCompleted", false);
             details.put("backfillDecisionReference", "change://audit/backfill-not-required");
             details.putNull("backfillEvidenceSha256");
             details.put("backfillExpectedEvents", 0);
             details.put("backfillActualEvents", 0);
             details.put("backfillMissingEvents", 0);
             details.put("reconciliationHealthy", true);
            details.put("retentionDryRunPassed", true);
            details.put("restorePassed", true);
            details.put("startedAt", "2026-07-20T06:00:00Z");
            details.put("finishedAt", "2026-07-20T07:00:00Z");
            details.put("approvedBy", "Database Operations Owner");
            return details;
        }

        private static ObjectNode targetUiJourneyDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("startedAt", "2026-07-20T08:00:00Z");
            details.put("finishedAt", "2026-07-20T09:00:00Z");
            details.put("targetBaseUrl", AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL);
            details.put("containsIdentifiers", false);
            details.put("blockingFindings", 0);
            details.put("privacyFindings", 0);
            ArrayNode operators = details.putArray("operators");
            addTargetUiOperator(operators.addObject(), "PRODUCT", "Product Release Owner", "08");
            addTargetUiOperator(operators.addObject(), "SECURITY", "Security Release Owner", "09");
            ArrayNode journeys = details.putArray("journeys");
            addTargetUiJourney(journeys.addObject(), "IAM");
            addTargetUiJourney(journeys.addObject(), "AGENT");
            addTargetUiJourney(journeys.addObject(), "SYSTEM");
            return details;
        }

        private static void addTargetUiOperator(
                ObjectNode operator,
                String role,
                String owner,
                String approvalMinute
        ) {
            operator.put("role", role);
            operator.put("owner", owner);
            operator.put("approvedAt", "2026-07-20T09:" + approvalMinute + ":00Z");
            operator.put("decisionReference", "approval://audit/inv-006/" + role.toLowerCase());
            operator.put("authenticityVerifiedExternally", true);
        }

        private static void addTargetUiJourney(ObjectNode journey, String domain) {
            journey.put("domain", domain);
            ArrayNode executions = journey.putArray("executions");
            addTargetUiExecution(executions.addObject(), "PRODUCT");
            addTargetUiExecution(executions.addObject(), "SECURITY");
        }

        private static void addTargetUiExecution(ObjectNode execution, String role) {
            execution.put("role", role);
            execution.put("result", "PASS");
            execution.putArray("actions").add("LIST").add("DETAIL").add("RELATED").add("DEEP_LINK");
        }

        private static ObjectNode accessibilityReviewDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("startedAt", "2026-07-20T08:00:00Z");
            details.put("finishedAt", "2026-07-20T09:00:00Z");
            details.put("containsIdentifiers", false);
            details.put("p0Findings", 0);
            details.put("criticalFindings", 0);
            details.put("seriousFindings", 0);
            details.putObject("reviewer")
                    .put("role", "ACCESSIBILITY_REVIEWER")
                    .put("owner", "Accessibility Release Reviewer")
                    .put("approvedAt", "2026-07-20T09:10:00Z")
                    .put("decisionReference", "approval://audit/gate-5/accessibility")
                    .put("authenticityVerifiedExternally", true);
            details.putObject("testEnvironment")
                    .put("browser", "Chromium")
                    .put("browserVersion", "138.0.7204.49")
                    .put("operatingSystem", "Windows")
                    .put("operatingSystemVersion", "11")
                    .put("screenReader", "NVDA")
                    .put("screenReaderVersion", "2025.1.2")
                    .put("keyboardOnly", true);
            ArrayNode states = details.putArray("states");
            for (String state : new String[]{
                    "NORMAL_LIST", "DETAIL_DRAWER", "ROLLOUT_DISABLED", "ACCESS_DENIED",
                    "DEGRADED_SOURCE", "EXPORT_CONFIRMATION"
            }) {
                addAccessibilityState(states.addObject(), state);
            }
            return details;
        }

        private static void addAccessibilityState(ObjectNode state, String stateName) {
            state.put("state", stateName);
            ArrayNode executions = state.putArray("executions");
            ObjectNode keyboard = executions.addObject();
            keyboard.put("mode", "KEYBOARD");
            keyboard.put("result", "PASS");
            keyboard.putArray("checks")
                    .add("FOCUS_ORDER").add("VISIBLE_FOCUS")
                    .add("NO_KEYBOARD_TRAP").add("OPERABLE_CONTROLS");
            ObjectNode screenReader = executions.addObject();
            screenReader.put("mode", "SCREEN_READER");
            screenReader.put("result", "PASS");
            screenReader.putArray("checks")
                    .add("LANDMARKS").add("NAMES_ROLES_VALUES")
                    .add("READING_ORDER").add("STATE_COMMUNICATION");
        }

        private static ObjectNode signOffDetails(String subject) {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("role", subject);
            details.put("owner", switch (subject) {
                case "product" -> "Product Owner";
                case "security" -> "Security Owner";
                case "privacy" -> "Privacy Owner";
                case "operations" -> "Operations Owner";
                default -> throw new IllegalArgumentException("unsupported sign-off role " + subject);
            });
            details.put("decision", "APPROVED");
            details.put("decidedAt", "2026-07-20T10:00:00Z");
            details.put("decisionReference", "approval://audit/" + subject);
            details.put("authenticityVerifiedExternally", true);
            return details;
        }

        private static ObjectNode drillDetails(String subject) {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("drill", subject);
            details.put("startedAt", "2026-07-20T08:00:00Z");
            details.put("finishedAt", "2026-07-20T09:00:00Z");
            details.putObject("safeInputs")
                    .put("fixtureScope", "ISOLATED_TEST_DATA")
                    .put("tenantCount", 1);
            details.putObject("expectedAggregateResult")
                    .put("recordsEvaluated", 10)
                    .put("outcome", "MATCHED");
            details.putObject("actualAggregateResult")
                    .put("recordsEvaluated", 10)
                    .put("outcome", "MATCHED");
            if ("alertFiringRecovery".equals(subject)) {
                details.put("alertFiredAt", "2026-07-20T08:20:00Z");
                details.put("alertRecoveredAt", "2026-07-20T08:40:00Z");
            } else {
                details.putNull("alertFiredAt");
                details.putNull("alertRecoveredAt");
            }
            details.put("reconciliationHealthyAfter", true);
            details.put("canonicalEvidenceDeleted", false);
            details.put("owner", "Audit Operations Owner");
            details.put("signOff", "APPROVED");
            details.put("decisionReference", "drill://audit/" + camelToKebab(subject));
            return details;
        }

        private static ObjectNode rollbackDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("changeReference", "change://audit/rollback-v1");
            details.put("startedAt", "2026-07-20T08:00:00Z");
            details.put("finishedAt", "2026-07-20T09:00:00Z");
            ObjectNode flags = details.putObject("flags");
            flags.put("rolloutPhase", "ROLLBACK");
            flags.put("uiEnabled", false);
            flags.put("exportEnabled", false);
            flags.put("outboxProjectorEnabled", false);
            flags.put("agentRuntimeProjectorEnabled", false);
            flags.put("agentOpsLegacyProjectorEnabled", false);
            flags.put("legacyAgentHistoryProjectorEnabled", false);
            flags.put("scheduleProjectorEnabled", false);
            details.putObject("before")
                    .put("canonicalEvents", 100)
                    .put("outboxRows", 100)
                    .put("totalReplayCount", 7)
                    .put("quarantinedOutbox", 1)
                    .put("publishedOutbox", 99);
            details.putObject("afterRollback")
                    .put("canonicalEvents", 101)
                    .put("outboxRows", 100)
                    .put("totalReplayCount", 8)
                    .put("quarantinedOutbox", 0)
                    .put("publishedOutbox", 100);
            details.putObject("replay")
                    .put("exactItemOnly", true)
                    .put("replayCountDelta", 1)
                    .put("canonicalRowsForSource", 1)
                    .put("terminalStatus", "PUBLISHED");
            details.putObject("databaseEvidence")
                    .put("querySha256", "a".repeat(64))
                    .put("beforeSnapshotSha256", "b".repeat(64))
                    .put("afterSnapshotSha256", "c".repeat(64))
                    .put("runtimeStateSha256", "d".repeat(64))
                    .put("targetBindingMatched", true)
                    .put("containsIdentifiers", false)
                    .put("restrictedSnapshotsIncluded", false);
            details.put("reconciliationHealthy", true);
            details.put("canonicalEvidenceDeleted", false);
            details.put("owner", "Audit Operations Owner");
            details.put("signOff", "APPROVED");
            details.put("decisionReference", "drill://audit/rollback-replay");
            return details;
        }

        private static ObjectNode observationDetails() {
            ObjectNode details = MAPPER.createObjectNode();
            details.put("startedAt", "2026-07-19T10:45:00Z");
            details.put("finishedAt", "2026-07-20T11:45:00Z");
            details.put("minimumHours", 24);
            details.put("runtimeCoverageRatio", 1.0d);
            details.put("reconciliationHealthy", true);
            details.put("blockingAlerts", 0);
            details.put("criticalIncidents", 0);
            details.put("privacyFindings", 0);
            details.put("sampleCount", 100);
            details.put("owner", "Audit Operations Owner");
            details.put("signOff", "APPROVED");
            details.put("decisionReference", "observation://audit/post-release");
            return details;
        }

        private static String sha256Unchecked(Path path) {
            try {
                return sha256(path);
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }

        Path manifestPath() {
            return manifestPath;
        }

        ObjectNode root() {
            return root;
        }

        ArrayNode artifacts() {
            return artifacts;
        }
    }
}
