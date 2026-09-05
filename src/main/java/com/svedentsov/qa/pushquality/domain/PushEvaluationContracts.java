package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.application
    .PushSemanticResolvedInferenceManifest.Manifest;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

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
        NEEDS_MAPPING,
        INVALID_SCHEMA
    }

    /**
     * Maps two required and three optional canonical v2 fields to physical
     * CSV headers. The mapping stays at the input adapter boundary.
     */
    public record ColumnMapping(
        String id,
        String insightTitle,
        String insightDescription,
        String pushTitle,
        String pushText
    ) {

        public ColumnMapping {
            id = normalized(id);
            insightTitle = normalized(insightTitle);
            insightDescription = normalized(insightDescription);
            pushTitle = normalized(pushTitle);
            pushText = normalized(pushText);
        }

        public boolean requiredComplete() {
            return pushTitle != null && pushText != null;
        }

        public boolean insightPairComplete() {
            return (insightTitle == null) == (insightDescription == null);
        }

        public boolean complete() {
            return requiredComplete() && insightPairComplete();
        }

        public List<String> selectedHeaders() {
            return java.util.stream.Stream.of(
                    id,
                    insightTitle,
                    insightDescription,
                    pushTitle,
                    pushText
                )
                .filter(Objects::nonNull)
                .toList();
        }

        public boolean distinct() {
            List<String> selected = selectedHeaders();
            return new java.util.HashSet<>(selected).size() == selected.size();
        }

        public static ColumnMapping canonical() {
            return new ColumnMapping(
                PushCandidateInputContract.ID,
                PushCandidateInputContract.INSIGHT_TITLE,
                PushCandidateInputContract.INSIGHT_DESCRIPTION,
                PushCandidateInputContract.PUSH_TITLE,
                PushCandidateInputContract.PUSH_TEXT
            );
        }
    }

    public record InputSchemaSnapshot(
        String schemaVersion,
        List<String> requiredHeaders,
        List<String> ignoredHeaders,
        ColumnMapping columnMapping
    ) {

        public InputSchemaSnapshot {
            schemaVersion = required(schemaVersion, "schemaVersion");
            requiredHeaders = List.copyOf(
                requiredHeaders == null ? List.of() : requiredHeaders
            );
            ignoredHeaders = List.copyOf(
                ignoredHeaders == null ? List.of() : ignoredHeaders
            );
            columnMapping = Objects.requireNonNull(
                columnMapping,
                "columnMapping"
            );
            if (!PushCandidateInputContract.SCHEMA_VERSION.equals(schemaVersion)
                || !PushCandidateInputContract.REQUIRED_HEADERS.equals(requiredHeaders)) {
                throw new IllegalArgumentException("unsupported push input schema");
            }
            if (!columnMapping.distinct()) {
                throw new IllegalArgumentException(
                    "one CSV header cannot map to multiple v2 fields"
                );
            }
        }

        public InputSchemaSnapshot(
            String schemaVersion,
            List<String> requiredHeaders,
            List<String> ignoredHeaders
        ) {
            this(
                schemaVersion,
                requiredHeaders,
                ignoredHeaders,
                ColumnMapping.canonical()
            );
        }

        public static InputSchemaSnapshot v2() {
            return new InputSchemaSnapshot(
                PushCandidateInputContract.SCHEMA_VERSION,
                PushCandidateInputContract.REQUIRED_HEADERS,
                List.of(),
                ColumnMapping.canonical()
            );
        }

        public static InputSchemaSnapshot fromHeaders(List<String> headers) {
            List<String> safeHeaders = headers == null ? List.of() : headers;
            Map<String, String> canonical = new LinkedHashMap<>();
            for (String header : safeHeaders) {
                String name = PushCandidateInputContract.canonicalHeader(header);
                if (PushCandidateInputContract.CANONICAL_HEADERS.contains(name)) {
                    canonical.put(name, header);
                }
            }
            return fromHeaders(
                safeHeaders,
                new ColumnMapping(
                    canonical.get(PushCandidateInputContract.ID),
                    canonical.get(PushCandidateInputContract.INSIGHT_TITLE),
                    canonical.get(PushCandidateInputContract.INSIGHT_DESCRIPTION),
                    canonical.get(PushCandidateInputContract.PUSH_TITLE),
                    canonical.get(PushCandidateInputContract.PUSH_TEXT)
                )
            );
        }

        public static InputSchemaSnapshot fromHeaders(
            List<String> headers,
            ColumnMapping mapping
        ) {
            List<String> safeHeaders = List.copyOf(
                headers == null ? List.of() : headers
            );
            ColumnMapping safeMapping = Objects.requireNonNull(
                mapping,
                "mapping"
            );
            if (!safeMapping.distinct()
                || !new java.util.HashSet<>(safeHeaders).containsAll(
                safeMapping.selectedHeaders()
            )) {
                throw new IllegalArgumentException(
                    "mapped headers must be distinct CSV headers"
                );
            }
            List<String> ignored = safeHeaders
                .stream()
                .filter(Objects::nonNull)
                .filter(header -> !safeMapping.selectedHeaders().contains(header))
                .map(String::trim)
                .toList();
            return new InputSchemaSnapshot(
                PushCandidateInputContract.SCHEMA_VERSION,
                PushCandidateInputContract.REQUIRED_HEADERS,
                ignored,
                safeMapping
            );
        }

        public boolean mappingReady() {
            return columnMapping.complete() && columnMapping.distinct();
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
        InputSchemaSnapshot inputSchema,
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
            inputSchema = Objects.requireNonNull(inputSchema, "inputSchema");
            errors = List.copyOf(errors == null ? List.of() : errors);
        }

        public Preflight(
            PreflightStatus status,
            String encoding,
            String delimiter,
            List<String> headers,
            int totalRows,
            int previewRowLimit,
            InputSchemaSnapshot inputSchema,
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
                inputSchema,
                errors
            );
        }

        public boolean startAllowed() {
            return status == PreflightStatus.READY
                && inputSchema.mappingReady()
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
                inputSchema,
                errors
            );
        }
    }

    public record StartRequest(
        UUID evaluationProfileId,
        String campaignContext,
        UUID referenceSnapshotId,
        ColumnMapping columnMapping
    ) {

        public StartRequest {
            evaluationProfileId = Objects.requireNonNull(evaluationProfileId, "evaluationProfileId");
            campaignContext = boundedNullable(
                campaignContext,
                "campaignContext",
                2_000
            );
        }

        public StartRequest(
            UUID evaluationProfileId,
            String campaignContext
        ) {
            this(
                evaluationProfileId,
                campaignContext,
                null,
                null
            );
        }

        public StartRequest(
            UUID evaluationProfileId,
            String campaignContext,
            UUID referenceSnapshotId
        ) {
            this(
                evaluationProfileId,
                campaignContext,
                referenceSnapshotId,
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
            if (!List.of("ADVISORY", "DECISION")
                .contains(requestedAiMode)) {
                throw new IllegalArgumentException(
                    "profile AI mode is invalid"
                );
            }
            PushEvaluationProfileSchemaCatalog.Definition schema =
                PushEvaluationProfileSchemaCatalog.require(
                    profileSchemaVersion
                );
            boolean managed = schema.managed();
            if (managed && scorePolicy != null
                && !scorePolicy.supports(profileSchemaVersion)) {
                throw new IllegalArgumentException(
                    "profile score policy does not match its schema"
                );
            }
        }

        public boolean published() {
            return "PUBLISHED".equals(status);
        }
    }

    /**
     * Immutable production scoring policy copied from one profile version.
     */
    public record ProfileScorePolicy(
        Map<String, Integer> weights,
        int rowThreshold,
        int batchThreshold,
        String reaction,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreSnapshotContracts.ScoreFormulaSnapshot scoreFormula,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot decisionPolicy
    ) {

        public ProfileScorePolicy {
            Map<String, Integer> copy = new LinkedHashMap<>();
            if (weights != null) {
                weights.forEach((code, weight) -> {
                    String normalized = required(
                        code,
                        "evaluatorCode"
                    ).toUpperCase(java.util.Locale.ROOT);
                    if (!normalized.matches("[A-Z][A-Z0-9_]{0,119}")) {
                        throw new IllegalArgumentException(
                            "evaluatorCode is invalid"
                        );
                    }
                    copy.put(normalized, weight);
                });
            }
            boolean invalidLegacyWeights = scoreFormula == null
                && copy.values().stream().anyMatch(value ->
                value == null || value != 1);
            boolean invalidNumericWeights = scoreFormula != null
                && (copy.values().stream().anyMatch(value ->
                value == null || value < 1 || value > 100)
                || !copy.keySet().equals(scoreFormula.definition()
                    .evaluatorWeights().stream()
                    .map(PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode)
                    .collect(java.util.stream.Collectors.toSet())));
            if (copy.isEmpty() || invalidLegacyWeights
                || invalidNumericWeights) {
                throw new IllegalArgumentException(
                    "profile score weights must cover selected evaluators"
                );
            }
            if (rowThreshold < 0 || rowThreshold > 100
                || batchThreshold < 0 || batchThreshold > 100) {
                throw new IllegalArgumentException(
                    "profile score thresholds must be within [0, 100]"
                );
            }
            if (decisionPolicy != null && scoreFormula == null) {
                throw new IllegalArgumentException(
                    "profile decision policy requires a numeric score formula"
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

        public boolean supports(String profileSchemaVersion) {
            return PushEvaluationProfileSchemaCatalog.managed(
                profileSchemaVersion
            ) && !weights.isEmpty();
        }
    }

    /**
     * Immutable schema-versioned profile authority snapshot for one run.
     */
    public record ProfileRuntimeSnapshot(
        String schemaVersion,
        UUID profileId,
        UUID profileFamilyId,
        int profileVersion,
        String profileSchemaVersion,
        String profileConfigFingerprint,
        String requestedAiMode,
        String effectiveAiMode,
        Instant capturedAt,
        ProfileScorePolicy scorePolicy,
        PushEvaluatorProfileContracts.Publication evaluatorPublication,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, Manifest> evaluatorInferenceManifests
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
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            boolean managed = PushEvaluationProfileSchemaCatalog.managed(
                profileSchemaVersion
            );
            if (managed && scorePolicy != null
                && !scorePolicy.supports(profileSchemaVersion)) {
                throw new IllegalArgumentException(
                    "profile runtime score policy is incompatible"
                );
            }
            if (evaluatorPublication == null) {
                throw new IllegalArgumentException(
                    "Profile runtime requires its exact evaluator publication"
                );
            }
            if ("DECISION".equals(effectiveAiMode)
                && !"DECISION".equals(requestedAiMode)) {
                throw new IllegalArgumentException(
                    "Decision authority was not requested by the profile"
                );
            }
            if (evaluatorPublication != null
                && (!profileId.equals(evaluatorPublication.profileId())
                || profileVersion != evaluatorPublication.profileVersion())) {
                throw new IllegalArgumentException(
                    "evaluator evaluator publication does not match runtime profile"
                );
            }
            LinkedHashMap<String, Manifest> inference =
                new LinkedHashMap<>();
            if (evaluatorInferenceManifests != null) {
                inference.putAll(evaluatorInferenceManifests);
            }
            inference.forEach((coordinate, manifest) -> {
                if (coordinate == null || !coordinate.matches(
                    "evaluator-version:[0-9a-fA-F-]{36}:[1-9][0-9]*"
                ) || manifest == null || manifest.taskType()
                    != PushSemanticRubricContracts.SemanticTaskType
                    .CONFIGURABLE_EVALUATOR_EXECUTE) {
                    throw new IllegalArgumentException(
                        "Evaluator inference snapshot is invalid"
                    );
                }
            });
            var expectedInference = evaluatorPublication.bindings().stream()
                .filter(binding -> binding.executionConfiguration().mechanism()
                    == PushEvaluatorPromptContracts.ExecutionMechanism.LLM)
                .map(binding -> "evaluator-version:"
                    + binding.evaluatorVersionId() + ":"
                    + binding.evaluatorVersion())
                .collect(java.util.stream.Collectors.toSet());
            if ((!inference.isEmpty()
                || "push-profile-run-lineage-v2".equals(schemaVersion))
                && !inference.keySet().equals(expectedInference)) {
                throw new IllegalArgumentException(
                    "Evaluator inference snapshot does not cover publication"
                );
            }
            evaluatorInferenceManifests = java.util.Collections
                .unmodifiableMap(inference);
        }

        public boolean managed() {
            return PushEvaluationProfileSchemaCatalog.managed(
                profileSchemaVersion
            );
        }

        public boolean automaticGateEligible() {
            return "DECISION".equals(effectiveAiMode);
        }

        private static String aiMode(String value) {
            String normalized = required(value, "aiMode").toUpperCase();
            if (!List.of("ADVISORY", "DECISION")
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
        String aiMode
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
            if (!List.of("LEGACY", "ADVISORY", "DECISION")
                .contains(aiMode)) {
                throw new IllegalArgumentException(
                    "evaluation profile option state is invalid"
                );
            }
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
        String idempotencyKeyHash,
        String sourceFilename
    ) {

        public Run withSourceFilename(String value) {
            return new Run(
                id, projectId, ownerId, sourceArtifactUri, sourceSha256,
                preflight, profileId, profileVersion, status, progress,
                totalRows, processedRows, totalScore, verdict,
                decisionVersion, createdAt, uploadedAt, startedAt, updatedAt,
                completedAt, failureCode, parentRunId, rootRunId, runType,
                version, configFingerprint, idempotencyKeyHash, value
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
                idempotencyKeyHash,
                sourceFilename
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
        Instant startedAt,
        UUID profileId,
        int profileVersion,
        Map<String, Object> inputSnapshot,
        String inputSnapshotHash,
        String configFingerprint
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
            Objects.requireNonNull(profileId, "profileId");
            if (profileVersion < 1) {
                throw new IllegalArgumentException(
                    "profileVersion must be positive"
                );
            }
            inputSnapshot = Map.copyOf(inputSnapshot);
            inputSnapshotHash = sha256(
                inputSnapshotHash,
                "inputSnapshotHash"
            );
            configFingerprint = sha256(
                configFingerprint,
                "configFingerprint"
            );
        }
    }

    public record StartCommit(
        UUID runId,
        UUID projectId,
        String ownerId,
        long expectedVersion,
        UUID profileId,
        int profileVersion,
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
            inputSnapshot = Map.copyOf(inputSnapshot);
            inputSnapshotHash = sha256(inputSnapshotHash, "inputSnapshotHash");
            configFingerprint = sha256(configFingerprint, "configFingerprint");
            Objects.requireNonNull(semanticApprovalId, "semanticApprovalId");
            idempotencyKeyHash = sha256(idempotencyKeyHash, "idempotencyKeyHash");
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    public record CsvRow(
        long rowNumber,
        String id,
        String insightTitle,
        String insightDescription,
        String pushTitle,
        String pushText
    ) {

        public CsvRow {
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            id = id == null || id.isEmpty() ? null : id;
            insightTitle = insightTitle == null || insightTitle.isBlank()
                ? null
                : insightTitle;
            insightDescription = insightDescription == null
                || insightDescription.isBlank()
                ? null
                : insightDescription;
            if ((insightTitle == null) != (insightDescription == null)) {
                throw new IllegalArgumentException(
                    "insightTitle and insightDescription must be provided together"
                );
            }
            pushTitle = Objects.requireNonNull(pushTitle, "pushTitle");
            pushText = Objects.requireNonNull(pushText, "pushText");
        }

    }

    /**
     * Parser-owned CSV tokens.  Consumers must select an explicit versioned
     * mapping; this type intentionally knows nothing about legacy candidates.
     */
    public record CsvTokenRow(
        long rowNumber,
        List<String> headers,
        List<String> values
    ) {

        public CsvTokenRow {
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            headers = List.copyOf(Objects.requireNonNull(headers, "headers"));
            values = List.copyOf(Objects.requireNonNull(values, "values"));
            if (headers.isEmpty() || headers.size() != values.size()) {
                throw new IllegalArgumentException(
                    "CSV token row header/value width must match"
                );
            }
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

    private static String boundedNullable(
        String value,
        String name,
        int maxLength
    ) {
        String normalized = normalized(value);
        if (normalized != null
            && normalized.codePointCount(0, normalized.length()) > maxLength) {
            throw new IllegalArgumentException(
                name + " exceeds " + maxLength + " characters"
            );
        }
        return normalized;
    }

    private static String sha256(String value, String name) {
        String normalized = required(value, name);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hash");
        }
        return normalized;
    }
}
