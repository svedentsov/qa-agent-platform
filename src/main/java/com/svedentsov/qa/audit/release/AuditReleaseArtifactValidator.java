package com.svedentsov.qa.audit.release;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.audit.release.AuditReleaseEvidenceValidator.AuditReleaseEvidenceValidationException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Strict semantic validator for every hash-bound artifact referenced by release-readiness v2. */
final class AuditReleaseArtifactValidator {

    static final int SCHEMA_VERSION = 1;
    static final long MAX_STRUCTURED_ARTIFACT_BYTES = 1024L * 1024L;

    private static final Pattern COMMIT_ID = Pattern.compile("[0-9a-f]{40}(?:[0-9a-f]{24})?");
    private static final Pattern BUILD_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{2,127}");
    private static final Pattern ARTIFACT_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{2,127}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)(^|[^a-z0-9])(tbd|todo|pending|replace[-_ ]?with|change[-_ ]?me|placeholder)([^a-z0-9]|$)"
    );
    private static final Set<String> PRIVACY_SURFACES = Set.of(
            "DB", "API", "LOGS", "METRICS", "BROWSER", "EXPORT"
    );
    private static final Set<String> FORBIDDEN_EVIDENCE_KEYS = Set.of(
            "password", "secret", "token", "payload", "prompt", "response", "credential",
            "authorization", "cookie", "email", "actorid", "userid", "targetid", "eventid",
            "sourceeventid", "sessionid", "requestid", "correlationid", "traceid", "runid"
    );
    private static final Set<String> GATE_FIELDS = Set.of(
            "criteriaTotal", "criteriaPassed", "blockingFindings", "approvedBy", "approvedAt",
            "decisionReference"
    );
    private static final Set<String> FEATURE_FLAG_FIELDS = Set.of(
            "flag", "enabled", "observedAt", "source"
    );
    private static final Set<String> COVERAGE_FIELDS = Set.of(
            "expected", "actual", "ratio", "reconciliationHealthy", "windowStartedAt",
            "windowFinishedAt", "matureExpectations", "violations", "eventTypes", "sourceClasses"
    );
    private static final Set<String> PRIVACY_FIELDS = Set.of(
            "findings", "surfaces", "scanStartedAt", "scanFinishedAt", "corpusVersion", "scanner"
    );
    private static final Set<String> PERFORMANCE_FIELDS = Set.of(
            "profileId", "approvedBy", "approvedAt", "datasetRows", "startedAt", "finishedAt",
            "synthetic", "productionLike", "budgetsMet", "blockingRegressions"
    );
    private static final Set<String> MIGRATION_FIELDS = Set.of(
            "flywayHead", "upgradePassed", "backfillRequired", "backfillApproved",
            "backfillCompleted", "backfillDecisionReference", "backfillEvidenceSha256",
            "backfillExpectedEvents", "backfillActualEvents", "backfillMissingEvents",
            "reconciliationHealthy", "retentionDryRunPassed", "restorePassed",
            "startedAt", "finishedAt", "approvedBy"
    );
    private static final Set<String> SIGN_OFF_FIELDS = Set.of(
            "role", "owner", "decision", "decidedAt", "decisionReference",
            "authenticityVerifiedExternally"
    );
    private static final Set<String> TARGET_UI_JOURNEY_FIELDS = Set.of(
            "startedAt", "finishedAt", "targetBaseUrl", "containsIdentifiers", "blockingFindings",
            "privacyFindings", "operators", "journeys"
    );
    private static final Set<String> TARGET_UI_OPERATOR_FIELDS = Set.of(
            "role", "owner", "approvedAt", "decisionReference", "authenticityVerifiedExternally"
    );
    private static final Set<String> TARGET_UI_DOMAIN_FIELDS = Set.of("domain", "executions");
    private static final Set<String> TARGET_UI_EXECUTION_FIELDS = Set.of("role", "result", "actions");
    private static final Set<String> TARGET_UI_ROLES = Set.of("PRODUCT", "SECURITY");
    private static final Set<String> TARGET_UI_DOMAINS = Set.of("IAM", "AGENT", "SYSTEM");
    private static final Set<String> TARGET_UI_ACTIONS = Set.of("LIST", "DETAIL", "RELATED", "DEEP_LINK");
    private static final Set<String> ACCESSIBILITY_REVIEW_FIELDS = Set.of(
            "startedAt", "finishedAt", "containsIdentifiers", "p0Findings", "criticalFindings",
            "seriousFindings", "reviewer", "testEnvironment", "states"
    );
    private static final Set<String> ACCESSIBILITY_REVIEWER_FIELDS = Set.of(
            "role", "owner", "approvedAt", "decisionReference", "authenticityVerifiedExternally"
    );
    private static final Set<String> ACCESSIBILITY_ENVIRONMENT_FIELDS = Set.of(
            "browser", "browserVersion", "operatingSystem", "operatingSystemVersion",
            "screenReader", "screenReaderVersion", "keyboardOnly"
    );
    private static final Set<String> ACCESSIBILITY_STATE_FIELDS = Set.of("state", "executions");
    private static final Set<String> ACCESSIBILITY_EXECUTION_FIELDS = Set.of("mode", "result", "checks");
    private static final Set<String> ACCESSIBILITY_STATES = Set.of(
            "NORMAL_LIST", "DETAIL_DRAWER", "ROLLOUT_DISABLED", "ACCESS_DENIED",
            "DEGRADED_SOURCE", "EXPORT_CONFIRMATION"
    );
    private static final Set<String> ACCESSIBILITY_MODES = Set.of("KEYBOARD", "SCREEN_READER");
    private static final Set<String> KEYBOARD_CHECKS = Set.of(
            "FOCUS_ORDER", "VISIBLE_FOCUS", "NO_KEYBOARD_TRAP", "OPERABLE_CONTROLS"
    );
    private static final Set<String> SCREEN_READER_CHECKS = Set.of(
            "LANDMARKS", "NAMES_ROLES_VALUES", "READING_ORDER", "STATE_COMMUNICATION"
    );
    private static final Set<String> DRILL_FIELDS = Set.of(
            "drill", "startedAt", "finishedAt", "safeInputs", "expectedAggregateResult",
            "actualAggregateResult", "alertFiredAt", "alertRecoveredAt",
            "reconciliationHealthyAfter", "canonicalEvidenceDeleted", "owner", "signOff",
            "decisionReference"
    );
    private static final Set<String> ROLLBACK_FIELDS = Set.of(
            "changeReference", "startedAt", "finishedAt", "flags", "before", "afterRollback",
            "replay", "databaseEvidence", "reconciliationHealthy", "canonicalEvidenceDeleted",
            "owner", "signOff", "decisionReference"
    );
    private static final Set<String> ROLLBACK_FLAG_FIELDS = Set.of(
            "rolloutPhase", "uiEnabled", "exportEnabled", "outboxProjectorEnabled",
            "agentRuntimeProjectorEnabled", "agentOpsLegacyProjectorEnabled",
            "legacyAgentHistoryProjectorEnabled", "scheduleProjectorEnabled"
    );
    private static final Set<String> COUNT_FIELDS = Set.of(
            "canonicalEvents", "outboxRows", "totalReplayCount", "quarantinedOutbox",
            "publishedOutbox"
    );
    private static final Set<String> REPLAY_FIELDS = Set.of(
            "exactItemOnly", "replayCountDelta", "canonicalRowsForSource", "terminalStatus"
    );
    private static final Set<String> ROLLBACK_DATABASE_EVIDENCE_FIELDS = Set.of(
            "querySha256", "beforeSnapshotSha256", "afterSnapshotSha256", "runtimeStateSha256",
            "targetBindingMatched", "containsIdentifiers", "restrictedSnapshotsIncluded"
    );
    private static final Set<String> OBSERVATION_FIELDS = Set.of(
            "startedAt", "finishedAt", "minimumHours", "runtimeCoverageRatio",
            "reconciliationHealthy", "blockingAlerts", "criticalIncidents", "privacyFindings",
            "sampleCount", "owner", "signOff", "decisionReference"
    );

    private final ObjectMapper mapper;

    AuditReleaseArtifactValidator() {
        JsonFactory factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        mapper = new ObjectMapper(factory)
                .findAndRegisterModules()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
    }

    ValidatedArtifact validate(byte[] bytes, ExpectedArtifact expected, Instant manifestGeneratedAt) {
        JsonNode tree;
        ArtifactDocument document;
        try {
            tree = mapper.readTree(bytes);
            require(tree != null && tree.isObject(), "artifact root must be a JSON object");
            rejectPlaceholders(tree, "$artifact", new HashSet<>());
            rejectSensitiveEvidenceKeys(tree, "$artifact");
            document = mapper.treeToValue(tree, ArtifactDocument.class);
        } catch (AuditReleaseEvidenceValidationException error) {
            throw error;
        } catch (JsonProcessingException error) {
            throw invalid("artifact JSON is not strict schema v1: " + safeMessage(error), error);
        } catch (IOException error) {
            throw invalid("artifact JSON cannot be read", error);
        }

        validateCommon(document, expected, manifestGeneratedAt);
        ObjectNode details = object(document.details(), "artifact.details");
        switch (document.artifactType()) {
            case GATE_RESULT, EXPORT_GATE_RESULT -> validateGate(details, document);
            case FEATURE_FLAG_STATE -> validateFeatureFlag(details, document);
            case PRODUCER_COVERAGE -> validateCoverage(details, document);
            case PRIVACY_SCAN -> validatePrivacy(details, document);
            case PERFORMANCE_REPORT -> validatePerformance(details, document);
            case MIGRATION_BACKFILL_RETENTION -> validateMigration(details, document);
            case TARGET_UI_JOURNEYS -> validateTargetUiJourneys(details, document);
            case ACCESSIBILITY_REVIEW -> validateAccessibilityReview(details, document);
            case SIGN_OFF -> validateSignOff(details, document);
            case OPERATIONAL_DRILL -> validateDrill(details, document);
            case ROLLBACK_DRILL -> validateRollback(details, document);
            case OBSERVATION_REPORT -> validateObservation(details, document);
        }
        return new ValidatedArtifact(document, details);
    }

    private static void validateCommon(
            ArtifactDocument document,
            ExpectedArtifact expected,
            Instant manifestGeneratedAt
    ) {
        require(document.schemaVersion() == SCHEMA_VERSION, "artifact.schemaVersion must be 1");
        require(expected.type().evidenceType.equals(document.evidenceType()),
                "artifact.evidenceType does not match artifact type");
        requirePattern(document.artifactId(), ARTIFACT_ID, "artifact.artifactId");
        require(expected.id().equals(document.artifactId()),
                "artifact.artifactId does not match manifest entry");
        require(document.artifactType() == expected.type(),
                "artifact.artifactType does not match manifest entry");
        require(expected.subject().equals(document.subject()),
                "artifact.subject does not match manifest entry");
        require(expected.type().environments.contains(document.environment()),
                "artifact.environment is not allowed for " + expected.type());
        requirePattern(document.commitId(), COMMIT_ID, "artifact.commitId");
        require(expected.commitId().equals(document.commitId()),
                "artifact.commitId does not match gate-supplied commit");
        requirePattern(document.buildId(), BUILD_ID, "artifact.buildId");
        require(expected.buildId().equals(document.buildId()),
                "artifact.buildId does not match gate-supplied build");
        require(expected.producedAt().equals(document.producedAt()),
                "artifact.producedAt does not match manifest entry");
        require(!document.producedAt().isAfter(manifestGeneratedAt),
                "artifact.producedAt is after manifest binding.generatedAt");
        require(expected.type().status.equals(document.status()),
                "artifact.status must be " + expected.type().status);
    }

    private static void validateGate(ObjectNode details, ArtifactDocument document) {
        exactFields(details, GATE_FIELDS, "artifact.details");
        long total = positiveInteger(details, "criteriaTotal", "artifact.details");
        require(integer(details, "criteriaPassed", "artifact.details") == total,
                "artifact.details.criteriaPassed must equal criteriaTotal");
        require(integer(details, "blockingFindings", "artifact.details") == 0,
                "artifact.details.blockingFindings must be zero");
        boundedText(details, "approvedBy", 200, "artifact.details");
        boundedText(details, "decisionReference", 512, "artifact.details");
        notAfter(instant(details, "approvedAt", "artifact.details"), document.producedAt(),
                "artifact.details.approvedAt");
    }

    private static void validateFeatureFlag(ObjectNode details, ArtifactDocument document) {
        exactFields(details, FEATURE_FLAG_FIELDS, "artifact.details");
        require("APP_AUDIT_EXPORT_ENABLED".equals(text(details, "flag", "artifact.details")),
                "artifact.details.flag must be APP_AUDIT_EXPORT_ENABLED");
        require(!bool(details, "enabled", "artifact.details"),
                "artifact.details.enabled must be false");
        require(Set.of("DEPLOYMENT_CONFIG", "RUNTIME_ACTUATOR").contains(
                        text(details, "source", "artifact.details")),
                "artifact.details.source is invalid");
        notAfter(instant(details, "observedAt", "artifact.details"), document.producedAt(),
                "artifact.details.observedAt");
    }

    private static void validateCoverage(ObjectNode details, ArtifactDocument document) {
        exactFields(details, COVERAGE_FIELDS, "artifact.details");
        long expected = positiveInteger(details, "expected", "artifact.details");
        require(integer(details, "actual", "artifact.details") == expected,
                "artifact.details.actual must equal expected");
        require(Double.compare(decimal(details, "ratio", "artifact.details"), 1.0d) == 0,
                "artifact.details.ratio must equal 1.0");
        require(bool(details, "reconciliationHealthy", "artifact.details"),
                "artifact.details.reconciliationHealthy must be true");
        require(bool(details, "matureExpectations", "artifact.details"),
                "artifact.details.matureExpectations must be true");
        require(integer(details, "violations", "artifact.details") == 0,
                "artifact.details.violations must be zero");
        require(integer(details, "eventTypes", "artifact.details")
                        == com.svedentsov.qa.audit.domain.AuditEventCatalog.eventTypes().size(),
                "artifact.details.eventTypes must equal the canonical event catalog");
        require(integer(details, "sourceClasses", "artifact.details") >= 12,
                "artifact.details.sourceClasses must cover all runtime source classes");
        interval(details, "windowStartedAt", "windowFinishedAt", document.producedAt(), "artifact.details");
    }

    private static void validatePrivacy(ObjectNode details, ArtifactDocument document) {
        exactFields(details, PRIVACY_FIELDS, "artifact.details");
        require(integer(details, "findings", "artifact.details") == 0,
                "artifact.details.findings must be zero");
        require(stringSet(details, "surfaces", "artifact.details").equals(PRIVACY_SURFACES),
                "artifact.details.surfaces must contain all protected surfaces exactly once");
        boundedText(details, "corpusVersion", 128, "artifact.details");
        boundedText(details, "scanner", 200, "artifact.details");
        interval(details, "scanStartedAt", "scanFinishedAt", document.producedAt(), "artifact.details");
    }

    private static void validatePerformance(ObjectNode details, ArtifactDocument document) {
        exactFields(details, PERFORMANCE_FIELDS, "artifact.details");
        boundedText(details, "profileId", 128, "artifact.details");
        boundedText(details, "approvedBy", 200, "artifact.details");
        positiveInteger(details, "datasetRows", "artifact.details");
        require(!bool(details, "synthetic", "artifact.details"),
                "artifact.details.synthetic must be false");
        require(bool(details, "productionLike", "artifact.details"),
                "artifact.details.productionLike must be true");
        require(bool(details, "budgetsMet", "artifact.details"),
                "artifact.details.budgetsMet must be true");
        require(integer(details, "blockingRegressions", "artifact.details") == 0,
                "artifact.details.blockingRegressions must be zero");
        notAfter(instant(details, "approvedAt", "artifact.details"), document.producedAt(),
                "artifact.details.approvedAt");
        interval(details, "startedAt", "finishedAt", document.producedAt(), "artifact.details");
    }

    private static void validateMigration(ObjectNode details, ArtifactDocument document) {
        exactFields(details, MIGRATION_FIELDS, "artifact.details");
        require("V430".equals(text(details, "flywayHead", "artifact.details")),
                "artifact.details.flywayHead must be V430");
        require(bool(details, "upgradePassed", "artifact.details"),
                "artifact.details.upgradePassed must be true");
        boolean backfillRequired = bool(details, "backfillRequired", "artifact.details");
        boolean backfillApproved = bool(details, "backfillApproved", "artifact.details");
        boolean backfillCompleted = bool(details, "backfillCompleted", "artifact.details");
        JsonNode backfillEvidence = details.get("backfillEvidenceSha256");
        long backfillExpected = nonNegativeInteger(details, "backfillExpectedEvents", "artifact.details");
        long backfillActual = nonNegativeInteger(details, "backfillActualEvents", "artifact.details");
        long backfillMissing = nonNegativeInteger(details, "backfillMissingEvents", "artifact.details");
        if (backfillRequired) {
            require(backfillApproved && backfillCompleted,
                    "required backfill must be approved and completed");
            require(backfillEvidence != null && backfillEvidence.isTextual()
                            && SHA_256.matcher(backfillEvidence.textValue()).matches(),
                    "required backfill must bind a valid reconciliation evidence SHA-256");
            require(backfillActual == backfillExpected && backfillMissing == 0,
                    "required backfill expected/actual must reconcile with zero missing events");
        } else {
            require(!backfillApproved && !backfillCompleted,
                    "non-required backfill must not claim approval or completion");
            require(backfillEvidence != null && backfillEvidence.isNull(),
                    "non-required backfill evidence SHA-256 must be null");
            require(backfillExpected == 0 && backfillActual == 0 && backfillMissing == 0,
                    "non-required backfill counts must be zero");
        }
        boundedText(details, "backfillDecisionReference", 512, "artifact.details");
        require(bool(details, "reconciliationHealthy", "artifact.details"),
                "artifact.details.reconciliationHealthy must be true");
        require(bool(details, "retentionDryRunPassed", "artifact.details"),
                "artifact.details.retentionDryRunPassed must be true");
        require(bool(details, "restorePassed", "artifact.details"),
                "artifact.details.restorePassed must be true");
        boundedText(details, "approvedBy", 200, "artifact.details");
        interval(details, "startedAt", "finishedAt", document.producedAt(), "artifact.details");
    }

    private static void validateSignOff(ObjectNode details, ArtifactDocument document) {
        exactFields(details, SIGN_OFF_FIELDS, "artifact.details");
        require(document.subject().equals(text(details, "role", "artifact.details")),
                "artifact.details.role must match artifact subject");
        boundedText(details, "owner", 200, "artifact.details");
        require("APPROVED".equals(text(details, "decision", "artifact.details")),
                "artifact.details.decision must be APPROVED");
        notAfter(instant(details, "decidedAt", "artifact.details"), document.producedAt(),
                "artifact.details.decidedAt");
        boundedText(details, "decisionReference", 512, "artifact.details");
        require(bool(details, "authenticityVerifiedExternally", "artifact.details"),
                "artifact.details.authenticityVerifiedExternally must be true");
    }

    private static void validateTargetUiJourneys(ObjectNode details, ArtifactDocument document) {
        exactFields(details, TARGET_UI_JOURNEY_FIELDS, "artifact.details");
        require("INV-006".equals(document.subject()),
                "TARGET_UI_JOURNEYS artifact subject must be INV-006");
        Instant started = instant(details, "startedAt", "artifact.details");
        Instant finished = instant(details, "finishedAt", "artifact.details");
        validateInterval(started, finished, document.producedAt(), "artifact.details");
        require(Duration.between(started, finished).compareTo(Duration.ofHours(8)) <= 0,
                "artifact target UI journey duration must not exceed 8 hours");
        require(AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL.equals(
                        text(details, "targetBaseUrl", "artifact.details")),
                "artifact.details.targetBaseUrl must be exactly "
                        + AuditReleaseEvidenceValidator.TARGET_UI_BASE_URL);
        require(!bool(details, "containsIdentifiers", "artifact.details"),
                "artifact.details.containsIdentifiers must be false");
        require(integer(details, "blockingFindings", "artifact.details") == 0,
                "artifact.details.blockingFindings must be zero");
        require(integer(details, "privacyFindings", "artifact.details") == 0,
                "artifact.details.privacyFindings must be zero");

        JsonNode operators = details.get("operators");
        require(operators != null && operators.isArray() && operators.size() == 2,
                "artifact.details.operators must contain exactly two entries");
        Set<String> operatorRoles = new HashSet<>();
        Set<String> operatorOwners = new HashSet<>();
        for (int index = 0; index < operators.size(); index++) {
            String path = "artifact.details.operators[" + index + "]";
            ObjectNode operator = object(operators.get(index), path);
            exactFields(operator, TARGET_UI_OPERATOR_FIELDS, path);
            String role = text(operator, "role", path);
            require(TARGET_UI_ROLES.contains(role), path + ".role is invalid");
            require(operatorRoles.add(role), "artifact.details.operators contains duplicate role " + role);
            String owner = boundedText(operator, "owner", 200, path);
            require(operatorOwners.add(owner),
                    "artifact.details.operators must contain two distinct named owners");
            boundedText(operator, "decisionReference", 512, path);
            Instant approvedAt = instant(operator, "approvedAt", path);
            require(!approvedAt.isBefore(finished), path + ".approvedAt is before journey completion");
            notAfter(approvedAt, document.producedAt(), path + ".approvedAt");
            require(bool(operator, "authenticityVerifiedExternally", path),
                    path + ".authenticityVerifiedExternally must be true");
        }
        require(operatorRoles.equals(TARGET_UI_ROLES),
                "artifact.details.operators must contain PRODUCT and SECURITY exactly once");

        JsonNode journeys = details.get("journeys");
        require(journeys != null && journeys.isArray() && journeys.size() == 3,
                "artifact.details.journeys must contain exactly three entries");
        Set<String> domains = new HashSet<>();
        for (int journeyIndex = 0; journeyIndex < journeys.size(); journeyIndex++) {
            String journeyPath = "artifact.details.journeys[" + journeyIndex + "]";
            ObjectNode journey = object(journeys.get(journeyIndex), journeyPath);
            exactFields(journey, TARGET_UI_DOMAIN_FIELDS, journeyPath);
            String domain = text(journey, "domain", journeyPath);
            require(TARGET_UI_DOMAINS.contains(domain), journeyPath + ".domain is invalid");
            require(domains.add(domain), "artifact.details.journeys contains duplicate domain " + domain);

            JsonNode executions = journey.get("executions");
            require(executions != null && executions.isArray() && executions.size() == 2,
                    journeyPath + ".executions must contain exactly two entries");
            Set<String> executionRoles = new HashSet<>();
            for (int executionIndex = 0; executionIndex < executions.size(); executionIndex++) {
                String executionPath = journeyPath + ".executions[" + executionIndex + "]";
                ObjectNode execution = object(executions.get(executionIndex), executionPath);
                exactFields(execution, TARGET_UI_EXECUTION_FIELDS, executionPath);
                String role = text(execution, "role", executionPath);
                require(TARGET_UI_ROLES.contains(role), executionPath + ".role is invalid");
                require(executionRoles.add(role), journeyPath + ".executions contains duplicate role " + role);
                require("PASS".equals(text(execution, "result", executionPath)),
                        executionPath + ".result must be PASS");
                require(stringSet(execution, "actions", executionPath).equals(TARGET_UI_ACTIONS),
                        executionPath + ".actions must contain LIST, DETAIL, RELATED and DEEP_LINK exactly once");
            }
            require(executionRoles.equals(TARGET_UI_ROLES),
                    journeyPath + ".executions must contain PRODUCT and SECURITY exactly once");
        }
        require(domains.equals(TARGET_UI_DOMAINS),
                "artifact.details.journeys must contain IAM, AGENT and SYSTEM exactly once");
    }

    private static void validateAccessibilityReview(ObjectNode details, ArtifactDocument document) {
        exactFields(details, ACCESSIBILITY_REVIEW_FIELDS, "artifact.details");
        require("AUD-GATE-5-04".equals(document.subject()),
                "ACCESSIBILITY_REVIEW artifact subject must be AUD-GATE-5-04");
        Instant started = instant(details, "startedAt", "artifact.details");
        Instant finished = instant(details, "finishedAt", "artifact.details");
        validateInterval(started, finished, document.producedAt(), "artifact.details");
        require(Duration.between(started, finished).compareTo(Duration.ofHours(8)) <= 0,
                "artifact accessibility review duration must not exceed 8 hours");
        require(!bool(details, "containsIdentifiers", "artifact.details"),
                "artifact.details.containsIdentifiers must be false");
        for (String finding : Set.of("p0Findings", "criticalFindings", "seriousFindings")) {
            require(integer(details, finding, "artifact.details") == 0,
                    "artifact.details." + finding + " must be zero");
        }

        ObjectNode reviewer = object(details.get("reviewer"), "artifact.details.reviewer");
        exactFields(reviewer, ACCESSIBILITY_REVIEWER_FIELDS, "artifact.details.reviewer");
        require("ACCESSIBILITY_REVIEWER".equals(text(reviewer, "role", "artifact.details.reviewer")),
                "artifact.details.reviewer.role must be ACCESSIBILITY_REVIEWER");
        boundedText(reviewer, "owner", 200, "artifact.details.reviewer");
        boundedText(reviewer, "decisionReference", 512, "artifact.details.reviewer");
        Instant approvedAt = instant(reviewer, "approvedAt", "artifact.details.reviewer");
        require(!approvedAt.isBefore(finished),
                "artifact.details.reviewer.approvedAt is before review completion");
        notAfter(approvedAt, document.producedAt(), "artifact.details.reviewer.approvedAt");
        require(bool(reviewer, "authenticityVerifiedExternally", "artifact.details.reviewer"),
                "artifact.details.reviewer.authenticityVerifiedExternally must be true");

        ObjectNode environment = object(details.get("testEnvironment"), "artifact.details.testEnvironment");
        exactFields(environment, ACCESSIBILITY_ENVIRONMENT_FIELDS, "artifact.details.testEnvironment");
        for (String field : Set.of(
                "browser", "browserVersion", "operatingSystem", "operatingSystemVersion",
                "screenReader", "screenReaderVersion")) {
            boundedText(environment, field, 200, "artifact.details.testEnvironment");
        }
        require(bool(environment, "keyboardOnly", "artifact.details.testEnvironment"),
                "artifact.details.testEnvironment.keyboardOnly must be true");

        JsonNode states = details.get("states");
        require(states != null && states.isArray() && states.size() == ACCESSIBILITY_STATES.size(),
                "artifact.details.states must contain exactly six entries");
        Set<String> stateNames = new HashSet<>();
        for (int stateIndex = 0; stateIndex < states.size(); stateIndex++) {
            String statePath = "artifact.details.states[" + stateIndex + "]";
            ObjectNode state = object(states.get(stateIndex), statePath);
            exactFields(state, ACCESSIBILITY_STATE_FIELDS, statePath);
            String stateName = text(state, "state", statePath);
            require(ACCESSIBILITY_STATES.contains(stateName), statePath + ".state is invalid");
            require(stateNames.add(stateName), "artifact.details.states contains duplicate state " + stateName);

            JsonNode executions = state.get("executions");
            require(executions != null && executions.isArray() && executions.size() == 2,
                    statePath + ".executions must contain exactly two entries");
            Set<String> modes = new HashSet<>();
            for (int executionIndex = 0; executionIndex < executions.size(); executionIndex++) {
                String executionPath = statePath + ".executions[" + executionIndex + "]";
                ObjectNode execution = object(executions.get(executionIndex), executionPath);
                exactFields(execution, ACCESSIBILITY_EXECUTION_FIELDS, executionPath);
                String mode = text(execution, "mode", executionPath);
                require(ACCESSIBILITY_MODES.contains(mode), executionPath + ".mode is invalid");
                require(modes.add(mode), statePath + ".executions contains duplicate mode " + mode);
                require("PASS".equals(text(execution, "result", executionPath)),
                        executionPath + ".result must be PASS");
                Set<String> requiredChecks = "KEYBOARD".equals(mode) ? KEYBOARD_CHECKS : SCREEN_READER_CHECKS;
                require(stringSet(execution, "checks", executionPath).equals(requiredChecks),
                        executionPath + ".checks does not match the required " + mode + " checks");
            }
            require(modes.equals(ACCESSIBILITY_MODES),
                    statePath + ".executions must contain KEYBOARD and SCREEN_READER exactly once");
        }
        require(stateNames.equals(ACCESSIBILITY_STATES),
                "artifact.details.states must contain all six mandatory Audit states exactly once");
    }

    private static void validateDrill(ObjectNode details, ArtifactDocument document) {
        exactFields(details, DRILL_FIELDS, "artifact.details");
        require(document.subject().equals(text(details, "drill", "artifact.details")),
                "artifact.details.drill must match artifact subject");
        Instant started = instant(details, "startedAt", "artifact.details");
        Instant finished = instant(details, "finishedAt", "artifact.details");
        validateInterval(started, finished, document.producedAt(), "artifact.details");
        ObjectNode safeInputs = object(details.get("safeInputs"), "artifact.details.safeInputs");
        ObjectNode expected = nonEmptyObject(details.get("expectedAggregateResult"),
                "artifact.details.expectedAggregateResult");
        ObjectNode actual = nonEmptyObject(details.get("actualAggregateResult"),
                "artifact.details.actualAggregateResult");
        require(actualSatisfiesExpected(expected, actual),
                "artifact.details.actualAggregateResult does not satisfy expectedAggregateResult");
        require(safeInputs.size() <= 64, "artifact.details.safeInputs has too many fields");
        Instant fired = optionalInstant(details, "alertFiredAt", "artifact.details");
        Instant recovered = optionalInstant(details, "alertRecoveredAt", "artifact.details");
        if ("alertFiringRecovery".equals(document.subject())) {
            require(fired != null && recovered != null,
                    "alertFiringRecovery drill must include alert firing and recovery timestamps");
        }
        require((fired == null) == (recovered == null),
                "alert firing and recovery timestamps must be both present or both absent");
        if (fired != null) {
            require(fired.isBefore(recovered), "alertFiredAt must be before alertRecoveredAt");
            notAfter(recovered, document.producedAt(), "artifact.details.alertRecoveredAt");
        }
        require(bool(details, "reconciliationHealthyAfter", "artifact.details"),
                "artifact.details.reconciliationHealthyAfter must be true");
        require(!bool(details, "canonicalEvidenceDeleted", "artifact.details"),
                "artifact.details.canonicalEvidenceDeleted must be false");
        boundedText(details, "owner", 200, "artifact.details");
        require("APPROVED".equals(text(details, "signOff", "artifact.details")),
                "artifact.details.signOff must be APPROVED");
        boundedText(details, "decisionReference", 512, "artifact.details");
    }

    private static void validateRollback(ObjectNode details, ArtifactDocument document) {
        exactFields(details, ROLLBACK_FIELDS, "artifact.details");
        boundedText(details, "changeReference", 512, "artifact.details");
        interval(details, "startedAt", "finishedAt", document.producedAt(), "artifact.details");
        ObjectNode flags = exactObject(details, "flags", ROLLBACK_FLAG_FIELDS, "artifact.details");
        require("ROLLBACK".equals(text(flags, "rolloutPhase", "artifact.details.flags")),
                "artifact.details.flags.rolloutPhase must be ROLLBACK");
        for (String flag : ROLLBACK_FLAG_FIELDS) {
            if (!"rolloutPhase".equals(flag)) {
                require(!bool(flags, flag, "artifact.details.flags"),
                        "artifact.details.flags." + flag + " must be false");
            }
        }
        ObjectNode before = exactObject(details, "before", COUNT_FIELDS, "artifact.details");
        ObjectNode after = exactObject(details, "afterRollback", COUNT_FIELDS, "artifact.details");
        COUNT_FIELDS.forEach(count -> {
            nonNegativeInteger(before, count, "artifact.details.before");
            nonNegativeInteger(after, count, "artifact.details.afterRollback");
        });
        require(nonNegativeInteger(after, "canonicalEvents", "artifact.details.afterRollback")
                        >= nonNegativeInteger(before, "canonicalEvents", "artifact.details.before"),
                "artifact.details.afterRollback.canonicalEvents must not decrease");
        require(nonNegativeInteger(after, "outboxRows", "artifact.details.afterRollback")
                        == nonNegativeInteger(before, "outboxRows", "artifact.details.before"),
                "artifact.details.afterRollback.outboxRows must remain exact");
        require(nonNegativeInteger(after, "totalReplayCount", "artifact.details.afterRollback")
                        - nonNegativeInteger(before, "totalReplayCount", "artifact.details.before") == 1,
                "artifact database-wide replay count delta must be one");
        require(nonNegativeInteger(before, "quarantinedOutbox", "artifact.details.before") == 1
                        && nonNegativeInteger(after, "quarantinedOutbox", "artifact.details.afterRollback") == 0,
                "artifact rollback must resolve one isolated quarantined row");
        require(nonNegativeInteger(after, "publishedOutbox", "artifact.details.afterRollback")
                        - nonNegativeInteger(before, "publishedOutbox", "artifact.details.before") == 1,
                "artifact published outbox delta must be one");
        ObjectNode replay = exactObject(details, "replay", REPLAY_FIELDS, "artifact.details");
        require(bool(replay, "exactItemOnly", "artifact.details.replay"),
                "artifact.details.replay.exactItemOnly must be true");
        require(integer(replay, "replayCountDelta", "artifact.details.replay") == 1,
                "artifact.details.replay.replayCountDelta must be one");
        require(integer(replay, "canonicalRowsForSource", "artifact.details.replay") == 1,
                "artifact.details.replay.canonicalRowsForSource must be one");
        require("PUBLISHED".equals(text(replay, "terminalStatus", "artifact.details.replay")),
                "artifact.details.replay.terminalStatus must be PUBLISHED");
        ObjectNode databaseEvidence = exactObject(
                details, "databaseEvidence", ROLLBACK_DATABASE_EVIDENCE_FIELDS, "artifact.details");
        for (String field : Set.of(
                "querySha256", "beforeSnapshotSha256", "afterSnapshotSha256", "runtimeStateSha256")) {
            require(SHA_256.matcher(text(databaseEvidence, field, "artifact.details.databaseEvidence")).matches(),
                    "artifact.details.databaseEvidence." + field + " must be lowercase SHA-256");
        }
        require(bool(databaseEvidence, "targetBindingMatched", "artifact.details.databaseEvidence"),
                "artifact.details.databaseEvidence.targetBindingMatched must be true");
        require(!bool(databaseEvidence, "containsIdentifiers", "artifact.details.databaseEvidence"),
                "artifact.details.databaseEvidence.containsIdentifiers must be false");
        require(!bool(databaseEvidence, "restrictedSnapshotsIncluded", "artifact.details.databaseEvidence"),
                "artifact.details.databaseEvidence.restrictedSnapshotsIncluded must be false");
        require(bool(details, "reconciliationHealthy", "artifact.details"),
                "artifact.details.reconciliationHealthy must be true");
        require(!bool(details, "canonicalEvidenceDeleted", "artifact.details"),
                "artifact.details.canonicalEvidenceDeleted must be false");
        boundedText(details, "owner", 200, "artifact.details");
        require("APPROVED".equals(text(details, "signOff", "artifact.details")),
                "artifact.details.signOff must be APPROVED");
        boundedText(details, "decisionReference", 512, "artifact.details");
    }

    private static void validateObservation(ObjectNode details, ArtifactDocument document) {
        exactFields(details, OBSERVATION_FIELDS, "artifact.details");
        Instant started = instant(details, "startedAt", "artifact.details");
        Instant finished = instant(details, "finishedAt", "artifact.details");
        validateInterval(started, finished, document.producedAt(), "artifact.details");
        long minimumHours = integer(details, "minimumHours", "artifact.details");
        require(minimumHours >= 24 && minimumHours <= 72,
                "artifact.details.minimumHours must be between 24 and 72");
        require(Duration.between(started, finished).compareTo(Duration.ofHours(minimumHours)) >= 0,
                "artifact observation duration is shorter than minimumHours");
        require(Double.compare(decimal(details, "runtimeCoverageRatio", "artifact.details"), 1.0d) == 0,
                "artifact.details.runtimeCoverageRatio must equal 1.0");
        require(bool(details, "reconciliationHealthy", "artifact.details"),
                "artifact.details.reconciliationHealthy must be true");
        for (String field : Set.of("blockingAlerts", "criticalIncidents", "privacyFindings")) {
            require(integer(details, field, "artifact.details") == 0,
                    "artifact.details." + field + " must be zero");
        }
        positiveInteger(details, "sampleCount", "artifact.details");
        boundedText(details, "owner", 200, "artifact.details");
        require("APPROVED".equals(text(details, "signOff", "artifact.details")),
                "artifact.details.signOff must be APPROVED");
        boundedText(details, "decisionReference", 512, "artifact.details");
    }

    private static boolean actualSatisfiesExpected(ObjectNode expected, ObjectNode actual) {
        Iterator<Map.Entry<String, JsonNode>> fields = expected.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (!field.getValue().equals(actual.get(field.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static ObjectNode exactObject(ObjectNode parent, String name, Set<String> fields, String path) {
        ObjectNode value = object(parent.get(name), path + "." + name);
        exactFields(value, fields, path + "." + name);
        return value;
    }

    private static ObjectNode nonEmptyObject(JsonNode node, String field) {
        ObjectNode value = object(node, field);
        require(!value.isEmpty(), field + " must not be empty");
        require(value.size() <= 64, field + " has too many fields");
        return value;
    }

    private static ObjectNode object(JsonNode node, String field) {
        require(node != null && node.isObject(), field + " must be an object");
        return (ObjectNode) node;
    }

    private static void exactFields(ObjectNode node, Set<String> expected, String field) {
        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        require(actual.equals(expected), field + " fields must be exactly " + expected);
    }

    private static String text(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isTextual() && !value.textValue().isBlank(),
                path + "." + name + " must be non-blank text");
        return value.textValue();
    }

    private static String boundedText(ObjectNode node, String name, int maximum, String path) {
        String value = text(node, name, path);
        require(value.length() <= maximum, path + "." + name + " exceeds " + maximum + " characters");
        return value;
    }

    private static long positiveInteger(ObjectNode node, String name, String path) {
        long value = integer(node, name, path);
        require(value > 0, path + "." + name + " must be positive");
        return value;
    }

    private static long nonNegativeInteger(ObjectNode node, String name, String path) {
        long value = integer(node, name, path);
        require(value >= 0, path + "." + name + " must be non-negative");
        return value;
    }

    private static long integer(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isIntegralNumber() && value.canConvertToLong(),
                path + "." + name + " must be an integer");
        return value.longValue();
    }

    private static double decimal(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isNumber() && Double.isFinite(value.doubleValue()),
                path + "." + name + " must be a finite number");
        return value.doubleValue();
    }

    private static boolean bool(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isBoolean(), path + "." + name + " must be boolean");
        return value.booleanValue();
    }

    private static Instant instant(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isTextual(), path + "." + name + " must be a timestamp");
        try {
            return Instant.parse(value.textValue());
        } catch (RuntimeException error) {
            throw invalid(path + "." + name + " must be an ISO-8601 UTC instant", error);
        }
    }

    private static Instant optionalInstant(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) {
            return null;
        }
        return instant(node, name, path);
    }

    private static Set<String> stringSet(ObjectNode node, String name, String path) {
        JsonNode value = node.get(name);
        require(value != null && value.isArray(), path + "." + name + " must be an array");
        Set<String> result = new HashSet<>();
        value.forEach(item -> {
            require(item.isTextual() && !item.textValue().isBlank(),
                    path + "." + name + " items must be non-blank text");
            require(result.add(item.textValue()), path + "." + name + " must not contain duplicates");
        });
        return Set.copyOf(result);
    }

    private static void interval(
            ObjectNode node,
            String startName,
            String finishName,
            Instant upperBound,
            String path
    ) {
        validateInterval(instant(node, startName, path), instant(node, finishName, path), upperBound, path);
    }

    private static void validateInterval(Instant start, Instant finish, Instant upperBound, String path) {
        require(start.isBefore(finish), path + " start must be before finish");
        notAfter(finish, upperBound, path + " finish");
    }

    private static void notAfter(Instant value, Instant upperBound, String field) {
        require(!value.isAfter(upperBound), field + " is after artifact.producedAt");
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

    private static void rejectSensitiveEvidenceKeys(JsonNode node, String path) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                String normalized = entry.getKey().replace("_", "").replace("-", "").toLowerCase();
                require(!FORBIDDEN_EVIDENCE_KEYS.contains(normalized),
                        "sensitive or high-cardinality field is forbidden at " + path + "." + entry.getKey());
                rejectSensitiveEvidenceKeys(entry.getValue(), path + "." + entry.getKey());
            });
        } else if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                rejectSensitiveEvidenceKeys(node.get(index), path + "[" + index + "]");
            }
        }
    }

    private static String requirePattern(String value, Pattern pattern, String field) {
        require(value != null && pattern.matcher(value).matches(), field + " has an invalid format");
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

    record ExpectedArtifact(
            String id,
            ArtifactType type,
            String subject,
            String commitId,
            String buildId,
            Instant producedAt
    ) {
    }

    record ValidatedArtifact(ArtifactDocument document, ObjectNode details) {
        String text(String name) {
            return details.path(name).textValue();
        }

        long integer(String name) {
            return details.path(name).longValue();
        }

        double decimal(String name) {
            return details.path(name).doubleValue();
        }

        boolean bool(String name) {
            return details.path(name).booleanValue();
        }

        Instant instant(String name) {
            return Instant.parse(details.path(name).textValue());
        }

        Set<String> strings(String name) {
            Set<String> values = new HashSet<>();
            details.path(name).forEach(value -> values.add(value.textValue()));
            return Set.copyOf(values);
        }
    }

    private record ArtifactDocument(
            int schemaVersion,
            String evidenceType,
            String artifactId,
            ArtifactType artifactType,
            String subject,
            String environment,
            String commitId,
            String buildId,
            Instant producedAt,
            String status,
            JsonNode details
    ) {
    }

    enum ArtifactType {
        GATE_RESULT("AUDIT_GATE_RESULT", "PASS", Set.of("STAGE", "PRODUCTION")),
        EXPORT_GATE_RESULT("AUDIT_EXPORT_GATE_RESULT", "PASS", Set.of("STAGE", "PRODUCTION")),
        FEATURE_FLAG_STATE("AUDIT_FEATURE_FLAG_STATE", "OFF", Set.of("PRODUCTION")),
        PRODUCER_COVERAGE("AUDIT_PRODUCER_COVERAGE", "PASSED", Set.of("PRODUCTION")),
        PRIVACY_SCAN("AUDIT_PRIVACY_SCAN", "PASSED", Set.of("STAGE", "PRODUCTION")),
        PERFORMANCE_REPORT("AUDIT_PERFORMANCE_REPORT", "PASSED", Set.of("STAGE")),
        MIGRATION_BACKFILL_RETENTION(
                "AUDIT_MIGRATION_BACKFILL_RETENTION", "PASSED", Set.of("PRODUCTION")),
        TARGET_UI_JOURNEYS(
                "AUDIT_TARGET_UI_JOURNEYS", "PASSED", Set.of("STAGE", "PRODUCTION")),
        ACCESSIBILITY_REVIEW(
                "AUDIT_ACCESSIBILITY_REVIEW", "PASSED", Set.of("STAGE", "PRODUCTION")),
        SIGN_OFF("AUDIT_SIGN_OFF", "APPROVED", Set.of("PRODUCTION")),
        OPERATIONAL_DRILL(
                "AUDIT_OPERATIONAL_DRILL", "PASSED", Set.of("STAGE", "ISOLATED_RESTORE")),
        ROLLBACK_DRILL(
                "AUDIT_ROLLBACK_REPLAY_DRILL", "PASSED", Set.of("STAGE", "ISOLATED_RESTORE")),
        OBSERVATION_REPORT("AUDIT_OBSERVATION_REPORT", "COMPLETE", Set.of("PRODUCTION"));

        private final String evidenceType;
        private final String status;
        private final Set<String> environments;

        ArtifactType(String evidenceType, String status, Set<String> environments) {
            this.evidenceType = evidenceType;
            this.status = status;
            this.environments = environments;
        }
    }
}
