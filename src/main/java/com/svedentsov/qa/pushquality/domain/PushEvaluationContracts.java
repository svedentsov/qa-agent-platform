package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Framework-free contracts shared by the Push Quality application boundary.
 */
public final class PushEvaluationContracts {

    private PushEvaluationContracts() {
    }

    public enum RunStatus {
        UPLOADED,
        VALIDATING,
        EVALUATING,
        AGGREGATING,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public enum RunType {
        INITIAL,
        FULL_RESCORE,
        ROW_CORRECTION
    }

    public enum PreflightStatus {
        READY,
        NEEDS_MAPPING
    }

    public record ColumnMapping(String userId, String title, String description) {

        public ColumnMapping {
            userId = normalized(userId);
            title = normalized(title);
            description = normalized(description);
        }

        public boolean complete() {
            return userId != null && title != null && description != null;
        }

        public List<String> selectedHeaders() {
            return List.of(userId, title, description);
        }
    }

    public record PreflightError(String code, String field, String message) {

        public PreflightError {
            code = required(code, "code");
            field = normalized(field);
            message = required(message, "message");
        }
    }

    public record Preflight(
            PreflightStatus status,
            String encoding,
            String delimiter,
            List<String> headers,
            int totalRows,
            int previewRowLimit,
            List<Map<String, String>> previewRows,
            ColumnMapping proposedColumnMapping,
            List<PreflightError> errors
    ) {

        public Preflight {
            status = Objects.requireNonNull(status, "status");
            encoding = required(encoding, "encoding");
            delimiter = required(delimiter, "delimiter");
            headers = List.copyOf(headers == null ? List.of() : headers);
            if (totalRows < 0 || previewRowLimit < 0) {
                throw new IllegalArgumentException("row counts must not be negative");
            }
            previewRows = (previewRows == null ? List.<Map<String, String>>of() : previewRows)
                    .stream()
                    .map(Map::copyOf)
                    .toList();
            if (previewRows.size() > previewRowLimit) {
                throw new IllegalArgumentException("preview exceeds previewRowLimit");
            }
            errors = List.copyOf(errors == null ? List.of() : errors);
        }

        public Preflight(
                PreflightStatus status,
                String encoding,
                String delimiter,
                List<String> headers,
                int totalRows,
                int previewRowLimit,
                ColumnMapping proposedColumnMapping,
                List<PreflightError> errors
        ) {
            this(
                    status,
                    encoding,
                    delimiter,
                    headers,
                    totalRows,
                    previewRowLimit,
                    List.of(),
                    proposedColumnMapping,
                    errors
            );
        }

        public boolean startAllowed() {
            return status == PreflightStatus.READY
                    && proposedColumnMapping != null
                    && proposedColumnMapping.complete()
                    && errors.isEmpty();
        }

        public Preflight withoutPreview() {
            return new Preflight(
                    status,
                    encoding,
                    delimiter,
                    headers,
                    totalRows,
                    previewRowLimit,
                    List.of(),
                    proposedColumnMapping,
                    errors
            );
        }
    }

    public record StartRequest(
            ColumnMapping columnMapping,
            UUID evaluationProfileId,
            String campaignType,
            String locale,
            String platform,
            UUID providerProfileId,
            String campaignContext,
            UUID referenceSnapshotId
    ) {

        public StartRequest {
            columnMapping = Objects.requireNonNull(columnMapping, "columnMapping");
            evaluationProfileId = Objects.requireNonNull(evaluationProfileId, "evaluationProfileId");
            campaignType = required(campaignType, "campaignType").toUpperCase();
            locale = required(locale, "locale");
            platform = required(platform, "platform").toUpperCase();
            providerProfileId = Objects.requireNonNull(providerProfileId, "providerProfileId");
            campaignContext = normalized(campaignContext);
            if (!columnMapping.complete()) {
                throw new IllegalArgumentException("columnMapping must be complete");
            }
            if (!List.of("PROMO", "REACTIVATION", "SERVICE").contains(campaignType)) {
                throw new IllegalArgumentException("unsupported campaignType");
            }
            if (!List.of("ANDROID", "IOS").contains(platform)) {
                throw new IllegalArgumentException("unsupported platform");
            }
        }

        public StartRequest(
                ColumnMapping columnMapping,
                UUID evaluationProfileId,
                String campaignType,
                String locale,
                String platform,
                UUID providerProfileId,
                String campaignContext
        ) {
            this(
                    columnMapping,
                    evaluationProfileId,
                    campaignType,
                    locale,
                    platform,
                    providerProfileId,
                    campaignContext,
                    null
            );
        }
    }

    public record PublishedProfile(
            UUID id,
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String status,
            String profileSchemaVersion,
            String configFingerprint,
            String requestedAiMode,
            boolean defaultProfile,
            List<PublishedPromptLineage> prompts,
            ProfileScorePolicy scorePolicy
    ) {

        public PublishedProfile {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(
                    profileFamilyId,
                    "profileFamilyId"
            );
            if (version < 1) {
                throw new IllegalArgumentException("profile version must be positive");
            }
            status = required(status, "status").toUpperCase();
            if (!List.of("PUBLISHED", "RETIRED").contains(status)) {
                throw new IllegalArgumentException("profile must be immutable");
            }
            profileSchemaVersion = required(
                    profileSchemaVersion,
                    "profileSchemaVersion"
            );
            configFingerprint = sha256(configFingerprint, "configFingerprint");
            requestedAiMode = required(
                    requestedAiMode,
                    "requestedAiMode"
            ).toUpperCase();
            if (!List.of("LEGACY", "ADVISORY", "DECISION")
                    .contains(requestedAiMode)) {
                throw new IllegalArgumentException(
                        "profile AI mode is invalid"
                );
            }
            prompts = List.copyOf(prompts == null ? List.of() : prompts);
            boolean managed = "push-evaluation-profile-v2".equals(
                    profileSchemaVersion
            );
            if (managed && (prompts.size() != 5
                    || prompts.stream()
                    .map(lineage -> lineage.prompt().taskType())
                    .distinct()
                    .count() != 5)) {
                throw new IllegalArgumentException(
                        "managed profile prompt lineage is incomplete"
                );
            }
        }

        /** Compatibility constructor for callers that predate profile scoring. */
        public PublishedProfile(
                UUID id,
                UUID projectId,
                UUID profileFamilyId,
                int version,
                String status,
                String profileSchemaVersion,
                String configFingerprint,
                String requestedAiMode,
                boolean defaultProfile,
                List<PublishedPromptLineage> prompts
        ) {
            this(
                    id,
                    projectId,
                    profileFamilyId,
                    version,
                    status,
                    profileSchemaVersion,
                    configFingerprint,
                    requestedAiMode,
                    defaultProfile,
                    prompts,
                    null
            );
        }

        /** Compatibility constructor for immutable pre-builder profiles. */
        public PublishedProfile(
                UUID id,
                UUID projectId,
                int version,
                String status,
                String configFingerprint
        ) {
            this(
                    id,
                    projectId,
                    id,
                    version,
                    status,
                    "push-evaluation-profile-v1",
                    configFingerprint,
                    "LEGACY",
                    false,
                    List.of(),
                    null
            );
        }

        public boolean published() {
            return "PUBLISHED".equals(status);
        }
    }

    /** Immutable production scoring policy copied from one profile version. */
    public record ProfileScorePolicy(
            Map<SemanticTaskType, Integer> weights,
            int rowThreshold,
            int batchThreshold,
            String reaction
    ) {

        public ProfileScorePolicy {
            EnumMap<SemanticTaskType, Integer> copy =
                    new EnumMap<>(SemanticTaskType.class);
            if (weights != null) {
                copy.putAll(weights);
            }
            if (copy.size() != SemanticTaskType.values().length
                    || copy.values().stream().anyMatch(value ->
                    value == null || value < 0 || value > 100)
                    || copy.values().stream().mapToInt(Integer::intValue)
                    .sum() != 100) {
                throw new IllegalArgumentException(
                        "profile score weights must cover five tasks and sum to 100"
                );
            }
            if (rowThreshold < 0 || rowThreshold > 100
                    || batchThreshold < 0 || batchThreshold > 100) {
                throw new IllegalArgumentException(
                        "profile score thresholds must be within [0, 100]"
                );
            }
            reaction = required(reaction, "reaction").toUpperCase();
            if (!List.of("SHOW", "REVIEW", "TIGHTEN")
                    .contains(reaction)) {
                throw new IllegalArgumentException(
                        "profile score reaction is invalid"
                );
            }
            weights = Map.copyOf(copy);
        }
    }

    /** Raw-text-free immutable binding copied from a published profile. */
    public record PublishedPromptLineage(
            PromptBinding prompt,
            PromptQualityState qualityStateAtPublication
    ) {

        public PublishedPromptLineage {
            prompt = Objects.requireNonNull(prompt, "prompt");
            qualityStateAtPublication = Objects.requireNonNull(
                    qualityStateAtPublication,
                    "qualityStateAtPublication"
            );
        }
    }

    /** Exact current report metadata frozen into one run at explicit start. */
    public record ProfilePromptRunLineage(
            PromptBinding prompt,
            PromptQualityState qualityStateAtPublication,
            PromptQualityState qualityStateAtStart,
            UUID calibrationJobId,
            String calibrationReportDigest,
            String calibrationFingerprint,
            String corpusVersion,
            String corpusManifestDigest,
            String oracleVersion,
            String modelRuntimeFingerprint,
            BigDecimal calibratedReliability,
            Instant calibrationCompletedAt,
            Instant calibrationExpiresAt
    ) {

        public ProfilePromptRunLineage {
            prompt = Objects.requireNonNull(prompt, "prompt");
            qualityStateAtPublication = Objects.requireNonNull(
                    qualityStateAtPublication,
                    "qualityStateAtPublication"
            );
            qualityStateAtStart = Objects.requireNonNull(
                    qualityStateAtStart,
                    "qualityStateAtStart"
            );
            boolean calibrated = qualityStateAtStart
                    == PromptQualityState.CALIBRATED;
            boolean complete = calibrationJobId != null
                    && calibrationReportDigest != null
                    && calibrationFingerprint != null
                    && corpusVersion != null
                    && corpusManifestDigest != null
                    && oracleVersion != null
                    && modelRuntimeFingerprint != null
                    && calibratedReliability != null
                    && calibrationCompletedAt != null
                    && calibrationExpiresAt != null;
            if (calibrated != complete) {
                throw new IllegalArgumentException(
                        "profile prompt calibration lineage is incomplete"
                );
            }
            if (calibrated) {
                calibrationReportDigest = sha256(
                        calibrationReportDigest,
                        "calibrationReportDigest"
                );
                calibrationFingerprint = sha256(
                        calibrationFingerprint,
                        "calibrationFingerprint"
                );
                corpusVersion = required(
                        corpusVersion,
                        "corpusVersion"
                );
                corpusManifestDigest = sha256(
                        corpusManifestDigest,
                        "corpusManifestDigest"
                );
                oracleVersion = required(oracleVersion, "oracleVersion");
                modelRuntimeFingerprint = sha256(
                        modelRuntimeFingerprint,
                        "modelRuntimeFingerprint"
                );
                if (!calibrationExpiresAt.isAfter(
                        calibrationCompletedAt
                )) {
                    throw new IllegalArgumentException(
                            "profile prompt calibration expiry is invalid"
                    );
                }
            } else if (calibrationJobId != null
                    || calibrationReportDigest != null
                    || calibrationFingerprint != null
                    || corpusVersion != null
                    || corpusManifestDigest != null
                    || oracleVersion != null
                    || modelRuntimeFingerprint != null
                    || calibratedReliability != null
                    || calibrationCompletedAt != null
                    || calibrationExpiresAt != null) {
                throw new IllegalArgumentException(
                        "uncalibrated prompt cannot carry report lineage"
                );
            }
            if (calibratedReliability != null
                    && (calibratedReliability.compareTo(BigDecimal.ZERO) < 0
                    || calibratedReliability.compareTo(BigDecimal.ONE) > 0)) {
                throw new IllegalArgumentException(
                        "calibrated reliability is invalid"
                );
            }
        }
    }

    /** Immutable profile and five-prompt authority snapshot for one run. */
    public record ProfileRuntimeSnapshot(
            String schemaVersion,
            UUID profileId,
            UUID profileFamilyId,
            int profileVersion,
            String profileSchemaVersion,
            String profileConfigFingerprint,
            String requestedAiMode,
            String effectiveAiMode,
            List<ProfilePromptRunLineage> prompts,
            Instant capturedAt,
            ProfileScorePolicy scorePolicy
    ) {

        public ProfileRuntimeSnapshot {
            schemaVersion = required(schemaVersion, "schemaVersion");
            Objects.requireNonNull(profileId, "profileId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (profileVersion < 1) {
                throw new IllegalArgumentException(
                        "profile runtime version must be positive"
                );
            }
            profileSchemaVersion = required(
                    profileSchemaVersion,
                    "profileSchemaVersion"
            );
            profileConfigFingerprint = sha256(
                    profileConfigFingerprint,
                    "profileConfigFingerprint"
            );
            requestedAiMode = aiMode(requestedAiMode);
            effectiveAiMode = aiMode(effectiveAiMode);
            prompts = List.copyOf(prompts == null ? List.of() : prompts);
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            boolean managed = "push-evaluation-profile-v2".equals(
                    profileSchemaVersion
            );
            if (managed && (prompts.size() != 5
                    || prompts.stream()
                    .map(lineage -> lineage.prompt().taskType())
                    .distinct()
                    .count() != 5)) {
                throw new IllegalArgumentException(
                        "profile runtime prompt lineage is incomplete"
                );
            }
            if ("DECISION".equals(effectiveAiMode)
                    && (!"DECISION".equals(requestedAiMode)
                    || prompts.stream().anyMatch(lineage ->
                    lineage.qualityStateAtStart()
                            != PromptQualityState.CALIBRATED))) {
                throw new IllegalArgumentException(
                        "automatic profile authority requires exact calibration"
                );
            }
        }

        /** Compatibility constructor for historical run snapshots. */
        public ProfileRuntimeSnapshot(
                String schemaVersion,
                UUID profileId,
                UUID profileFamilyId,
                int profileVersion,
                String profileSchemaVersion,
                String profileConfigFingerprint,
                String requestedAiMode,
                String effectiveAiMode,
                List<ProfilePromptRunLineage> prompts,
                Instant capturedAt
        ) {
            this(
                    schemaVersion,
                    profileId,
                    profileFamilyId,
                    profileVersion,
                    profileSchemaVersion,
                    profileConfigFingerprint,
                    requestedAiMode,
                    effectiveAiMode,
                    prompts,
                    capturedAt,
                    null
            );
        }

        public boolean managed() {
            return "push-evaluation-profile-v2".equals(
                    profileSchemaVersion
            );
        }

        public boolean automaticGateEligible() {
            return "DECISION".equals(effectiveAiMode);
        }

        public String calibrationBundleVersion() {
            return managed()
                    ? "profile-v" + profileVersion + "-"
                    + profileConfigFingerprint.substring(0, 12)
                    : "legacy-profile-v" + profileVersion;
        }

        private static String aiMode(String value) {
            String normalized = required(value, "aiMode").toUpperCase();
            if (!List.of("LEGACY", "ADVISORY", "DECISION")
                    .contains(normalized)) {
                throw new IllegalArgumentException(
                        "profile runtime AI mode is invalid"
                );
            }
            return normalized;
        }
    }

    public record EvaluationProfileOption(
            UUID id,
            UUID profileFamilyId,
            String name,
            int version,
            boolean defaultProfile,
            String aiMode,
            String calibrationState
    ) {

        public EvaluationProfileOption {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(
                    profileFamilyId,
                    "profileFamilyId"
            );
            if (name == null || name.isBlank() || name.length() > 160) {
                throw new IllegalArgumentException(
                        "evaluation profile name is invalid"
                );
            }
            name = name.trim();
            if (version < 1) {
                throw new IllegalArgumentException(
                        "evaluation profile version is invalid"
                );
            }
            aiMode = required(aiMode, "aiMode").toUpperCase();
            calibrationState = required(
                    calibrationState,
                    "calibrationState"
            ).toUpperCase();
            if (!List.of("LEGACY", "ADVISORY", "DECISION")
                    .contains(aiMode)
                    || !List.of(
                    "LEGACY",
                    "NEEDS_CHECK",
                    "CALIBRATED_AT_PUBLICATION"
            ).contains(calibrationState)) {
                throw new IllegalArgumentException(
                        "evaluation profile option state is invalid"
                );
            }
        }

        public EvaluationProfileOption(
                UUID id,
                String name,
                int version
        ) {
            this(
                    id,
                    id,
                    name,
                    version,
                    false,
                    "LEGACY",
                    "LEGACY"
            );
        }
    }

    public record Run(
            UUID id,
            UUID projectId,
            String ownerId,
            String sourceArtifactUri,
            String sourceSha256,
            Preflight preflight,
            UUID profileId,
            Integer profileVersion,
            RunStatus status,
            double progress,
            int totalRows,
            int processedRows,
            Double totalScore,
            String verdict,
            long decisionVersion,
            Instant createdAt,
            Instant uploadedAt,
            Instant startedAt,
            Instant updatedAt,
            Instant completedAt,
            String failureCode,
            UUID parentRunId,
            UUID rootRunId,
            RunType runType,
            long version,
            String configFingerprint,
            String idempotencyKeyHash
    ) {

        public Run(
                UUID id,
                UUID projectId,
                String ownerId,
                String sourceArtifactUri,
                String sourceSha256,
                Preflight preflight,
                UUID profileId,
                Integer profileVersion,
                RunStatus status,
                double progress,
                int totalRows,
                int processedRows,
                Double totalScore,
                String verdict,
                long decisionVersion,
                Instant createdAt,
                Instant uploadedAt,
                Instant startedAt,
                Instant updatedAt,
                Instant completedAt,
                String failureCode,
                RunType runType,
                long version,
                String configFingerprint,
                String idempotencyKeyHash
        ) {
            this(
                    id,
                    projectId,
                    ownerId,
                    sourceArtifactUri,
                    sourceSha256,
                    preflight,
                    profileId,
                    profileVersion,
                    status,
                    progress,
                    totalRows,
                    processedRows,
                    totalScore,
                    verdict,
                    decisionVersion,
                    createdAt,
                    uploadedAt,
                    startedAt,
                    updatedAt,
                    completedAt,
                    failureCode,
                    null,
                    null,
                    runType,
                    version,
                    configFingerprint,
                    idempotencyKeyHash
            );
        }

        public Run {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            ownerId = required(ownerId, "ownerId");
            sourceSha256 = sha256(sourceSha256, "sourceSha256");
            preflight = Objects.requireNonNull(preflight, "preflight");
            status = Objects.requireNonNull(status, "status");
            runType = Objects.requireNonNull(runType, "runType");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            uploadedAt = Objects.requireNonNull(uploadedAt, "uploadedAt");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        public boolean evaluationStarted() {
            return startedAt != null;
        }

        public String etag() {
            return "\"push-draft-" + version + "\"";
        }

        /**
         * Restores the bounded, request-local upload preview on the value returned
         * to the controller. The persisted projection deliberately stores only
         * {@link Preflight#withoutPreview()} so raw push content cannot be recovered
         * by later status reads.
         */
        public Run withPreflight(Preflight responsePreflight) {
            return new Run(
                    id,
                    projectId,
                    ownerId,
                    sourceArtifactUri,
                    sourceSha256,
                    Objects.requireNonNull(responsePreflight, "responsePreflight"),
                    profileId,
                    profileVersion,
                    status,
                    progress,
                    totalRows,
                    processedRows,
                    totalScore,
                    verdict,
                    decisionVersion,
                    createdAt,
                    uploadedAt,
                    startedAt,
                    updatedAt,
                    completedAt,
                    failureCode,
                    parentRunId,
                    rootRunId,
                    runType,
                    version,
                    configFingerprint,
                    idempotencyKeyHash
            );
        }
    }

    public record RescoreCommit(
            UUID runId,
            UUID parentRunId,
            UUID projectId,
            String ownerId,
            String sourceArtifactUri,
            String sourceSha256,
            UUID semanticApprovalId,
            String idempotencyKeyHash,
            Instant startedAt
    ) {

        public RescoreCommit {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            if (runId.equals(parentRunId)) {
                throw new IllegalArgumentException(
                        "rescore run must differ from its parent"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            ownerId = required(ownerId, "ownerId");
            sourceArtifactUri = required(
                    sourceArtifactUri,
                    "sourceArtifactUri"
            );
            sourceSha256 = sha256(sourceSha256, "sourceSha256");
            Objects.requireNonNull(semanticApprovalId, "semanticApprovalId");
            idempotencyKeyHash = sha256(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    public record StartCommit(
            UUID runId,
            UUID projectId,
            String ownerId,
            long expectedVersion,
            UUID profileId,
            int profileVersion,
            Map<String, Object> columnMapping,
            Map<String, Object> inputSnapshot,
            String inputSnapshotHash,
            String configFingerprint,
            UUID semanticApprovalId,
            String idempotencyKeyHash,
            Instant startedAt
    ) {

        public StartCommit {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            ownerId = required(ownerId, "ownerId");
            if (expectedVersion < 0 || profileVersion < 1) {
                throw new IllegalArgumentException("invalid version");
            }
            Objects.requireNonNull(profileId, "profileId");
            columnMapping = Map.copyOf(columnMapping);
            inputSnapshot = Map.copyOf(inputSnapshot);
            inputSnapshotHash = sha256(inputSnapshotHash, "inputSnapshotHash");
            configFingerprint = sha256(configFingerprint, "configFingerprint");
            Objects.requireNonNull(semanticApprovalId, "semanticApprovalId");
            idempotencyKeyHash = sha256(idempotencyKeyHash, "idempotencyKeyHash");
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    public record CsvRow(long rowNumber, String userId, String title, String description) {

        public CsvRow {
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            userId = Objects.requireNonNull(userId, "userId");
            title = Objects.requireNonNull(title, "title");
            description = Objects.requireNonNull(description, "description");
        }
    }

    private static String required(String value, String name) {
        String normalized = normalized(value);
        if (normalized == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return normalized;
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String sha256(String value, String name) {
        String normalized = required(value, name);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hash");
        }
        return normalized;
    }
}
