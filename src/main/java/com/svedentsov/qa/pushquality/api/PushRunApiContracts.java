package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.EvaluatorPlanLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StateTransition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushRunApiContracts {

    private PushRunApiContracts() {
    }

    public record EvaluationProjectOptionResponse(UUID id, String name) {

        public static EvaluationProjectOptionResponse from(
            PushEvaluationUploadService.ProjectOption option
        ) {
            return new EvaluationProjectOptionResponse(
                option.id(),
                option.name()
            );
        }
    }

    public record EvaluationHistoryResponse(
        UUID projectId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<EvaluationHistoryItemResponse> items
    ) {

        public static EvaluationHistoryResponse from(
            RunHistoryPage value
        ) {
            return from(value, "/api/v1");
        }

        private static EvaluationHistoryResponse from(
            RunHistoryPage value,
            String apiPrefix
        ) {
            return new EvaluationHistoryResponse(
                value.projectId(),
                value.page(),
                value.size(),
                value.totalItems(),
                value.totalPages(),
                value.items().stream()
                    .map(item -> EvaluationHistoryItemResponse.from(
                        item,
                        apiPrefix
                    ))
                    .toList()
            );
        }
    }

    public record EvaluationHistoryItemResponse(
        UUID runId,
        String sourceSha256,
        String sourceFilename,
        String auditName,
        String auditDescription,
        String sourceState,
        String status,
        double progress,
        int totalRows,
        int processedRows,
        long completedChecks,
        long totalChecks,
        long inputTokens,
        long outputTokens,
        long totalTokens,
        long llmCallCount,
        long llmAverageLatencyMillis,
        long llmTimingCallCount,
        Long llmAverageInputProcessingMillis,
        Long llmAverageOutputProcessingMillis,
        Double llmAverageInputTokensPerSecond,
        Double llmAverageOutputTokensPerSecond,
        long llmLifecycleTimingCallCount,
        Long llmAverageProviderTotalMillis,
        Long llmAverageProviderLoadMillis,
        Long llmMaximumProviderLoadMillis,
        Long llmAverageEffectiveInputMillis,
        Long llmAverageWarmInputMillis,
        Double llmEffectiveInputTokensPerSecond,
        Double llmWarmInputTokensPerSecond,
        long durationMillis,
        Double totalScore,
        String verdict,
        String runType,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant startedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant updatedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant completedAt,
        String statusUrl,
        String resultUrl
    ) {

        private static EvaluationHistoryItemResponse from(
            RunHistoryItem value,
            String apiPrefix
        ) {
            String apiBase = apiPrefix + "/push-evaluations/"
                + value.runId();
            return new EvaluationHistoryItemResponse(
                value.runId(),
                value.sourceSha256(),
                value.sourceFilename(),
                value.auditName(),
                value.auditDescription(),
                publicSourceState(value.sourceState()),
                value.status().name(),
                value.progress(),
                value.totalRows(),
                value.processedRows(),
                value.completedChecks(),
                value.totalChecks(),
                value.inputTokens(),
                value.outputTokens(),
                value.totalTokens(),
                value.llmCallCount(),
                value.llmAverageLatencyMillis(),
                value.llmTimingCallCount(),
                value.llmAverageInputProcessingMillis(),
                value.llmAverageOutputProcessingMillis(),
                value.llmAverageInputTokensPerSecond(),
                value.llmAverageOutputTokensPerSecond(),
                value.llmLifecycleTimingCallCount(),
                value.llmAverageProviderTotalMillis(),
                value.llmAverageProviderLoadMillis(),
                value.llmMaximumProviderLoadMillis(),
                value.llmAverageEffectiveInputMillis(),
                value.llmAverageWarmInputMillis(),
                value.llmEffectiveInputTokensPerSecond(),
                value.llmWarmInputTokensPerSecond(),
                value.durationMillis(),
                value.totalScore(),
                value.verdict() == null
                    ? null
                    : value.verdict().name(),
                value.runType().name(),
                value.createdAt(),
                value.startedAt(),
                value.updatedAt(),
                value.completedAt(),
                apiBase,
                "/ai-agent-testing/push-quality/" + value.runId()
            );
        }
    }

    public record StartEvaluationRequest(
        @Valid ColumnMappingRequest columnMapping,
        @NotNull UUID evaluationProfileId,
        @Size(max = 2_000) String campaignContext,
        UUID referenceSnapshotId
    ) {

        public StartRequest toDomain() {
            return new StartRequest(
                evaluationProfileId,
                campaignContext,
                referenceSnapshotId,
                columnMapping == null ? null : columnMapping.toDomain()
            );
        }
    }

    public record UpdateEvaluationMetadataRequest(
        @NotBlank
        @Size(max = 160)
        String auditName,
        @Size(max = 1000)
        String auditDescription
    ) implements StrictJsonInput {
    }

    public record RescoreEvaluationRequest(
        @NotNull UUID evaluationProfileId,
        @Positive int evaluationProfileVersion
    ) {
    }

    public record ColumnMappingRequest(
        String id,
        String insightTitle,
        String insightDescription,
        @NotBlank String pushTitle,
        @NotBlank String pushText
    ) {

        ColumnMapping toDomain() {
            return new ColumnMapping(
                id,
                insightTitle,
                insightDescription,
                pushTitle,
                pushText
            );
        }
    }

    public record EvaluationProfileOptionResponse(
        UUID id,
        UUID profileFamilyId,
        String name,
        int version,
        boolean defaultProfile,
        String aiMode
    ) {

        static EvaluationProfileOptionResponse from(
            EvaluationProfileOption value
        ) {
            return new EvaluationProfileOptionResponse(
                value.id(),
                value.profileFamilyId(),
                value.name(),
                value.version(),
                value.defaultProfile(),
                value.aiMode()
            );
        }

    }

    public record EvaluationResponse(
        UUID runId,
        UUID projectId,
        String status,
        boolean evaluationStarted,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant startedAt,
        String sourceSha256,
        String sourceFilename,
        String auditName,
        String auditDescription,
        String sourceState,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant retentionDeadline,
        PreflightResponse preflight,
        List<PreflightErrorResponse> preflightErrors,
        boolean schemaReady,
        boolean startAllowed,
        List<String> allowedActions,
        double progress,
        int totalRows,
        int processedRows,
        boolean partialFailure,
        int partialFailureCount,
        Double totalScore,
        String verdict,
        long decisionVersion,
        String runType,
        UUID parentRunId,
        UUID rootRunId,
        String failureCode,
        JobResponse job,
        EvaluatorPlanResponse evaluatorPlan,
        List<StateTransitionResponse> timeline,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant uploadedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant updatedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant completedAt,
        String etag,
        String statusUrl,
        String startUrl,
        String rowsUrl,
        String cancelUrl,
        String retryUrl,
        String rescoreUrl
    ) {

        public static EvaluationResponse from(StatusProjection projection) {
            return from(projection, projection.preflight(), "/api/v1");
        }

        /**
         * Upload is the only full evaluation response allowed to carry the
         * bounded plaintext preview. Later draft preview reads use the dedicated
         * no-store endpoint and never add raw rows to lifecycle projections.
         */
        public static EvaluationResponse fromUpload(
            StatusProjection projection,
            Preflight uploadPreflight
        ) {
            return fromUpload(projection, uploadPreflight, "/api/v1");
        }

        private static EvaluationResponse fromUpload(
            StatusProjection projection,
            Preflight uploadPreflight,
            String apiPrefix
        ) {
            if (projection.status() != RunStatus.UPLOADED
                || projection.evaluationStarted()) {
                throw new IllegalArgumentException(
                    "Upload response requires a never-started UPLOADED projection"
                );
            }
            return from(projection, uploadPreflight, apiPrefix);
        }

        private static EvaluationResponse from(
            StatusProjection projection,
            Preflight responsePreflight,
            String apiPrefix
        ) {
            boolean startAllowed = projection.startAllowed();
            String base = apiPrefix + "/push-evaluations/"
                + projection.runId();
            return new EvaluationResponse(
                projection.runId(),
                projection.projectId(),
                projection.status().name(),
                projection.evaluationStarted(),
                projection.startedAt(),
                projection.sourceSha256(),
                projection.sourceFilename(),
                projection.auditName(),
                projection.auditDescription(),
                publicSourceState(projection.sourceState()),
                projection.retentionDeadline(),
                PreflightResponse.from(responsePreflight),
                responsePreflight.errors().stream()
                    .map(PreflightErrorResponse::from)
                    .toList(),
                responsePreflight.startAllowed(),
                startAllowed,
                allowedActions(projection, startAllowed),
                projection.progress(),
                projection.totalRows(),
                projection.processedRows(),
                projection.partialFailureCount() > 0,
                projection.partialFailureCount(),
                projection.totalScore(),
                projection.verdict() == null
                    ? null
                    : projection.verdict().name(),
                projection.decisionVersion(),
                projection.runType().name(),
                projection.parentRunId(),
                projection.rootRunId(),
                projection.failureCode(),
                JobResponse.from(projection.job()),
                EvaluatorPlanResponse.from(projection.evaluatorPlan()),
                projection.timeline().stream()
                    .map(StateTransitionResponse::from)
                    .toList(),
                projection.createdAt(),
                projection.uploadedAt(),
                projection.updatedAt(),
                projection.completedAt(),
                "\"push-draft-" + projection.version() + "\"",
                base,
                base + "/start",
                base + "/rows",
                base + "/cancel",
                base + "/retry",
                base + "/rescore"
            );
        }

        private static List<String> allowedActions(
            StatusProjection projection,
            boolean startAllowed
        ) {
            if (projection.status() == RunStatus.UPLOADED) {
                return startAllowed ? List.of("START", "CANCEL") : List.of("CANCEL");
            }
            if (List.of(
                RunStatus.VALIDATING,
                RunStatus.EVALUATING,
                RunStatus.AGGREGATING
            ).contains(projection.status())) {
                if (projection.status() == RunStatus.EVALUATING
                    && projection.job() != null) {
                    if (projection.job().status() == JobStatus.PAUSED) {
                        return List.of("RESUME", "CANCEL");
                    }
                    if (projection.job().pauseRequestedAt() != null) {
                        return List.of("RESUME", "CANCEL");
                    }
                    if (projection.job().status() == JobStatus.RETRY_WAIT) {
                        return List.of("RETRY", "PAUSE", "CANCEL");
                    }
                    return List.of("PAUSE", "CANCEL");
                }
                if (projection.job() != null
                    && projection.job().status()
                    == JobStatus.RETRY_WAIT) {
                    return List.of("RETRY", "CANCEL");
                }
                return List.of("CANCEL");
            }
            if (projection.status() == RunStatus.FAILED) {
                if (sourceAvailable(projection)
                    && projection.retentionDeadline() != null
                    && projection.retentionDeadline().isAfter(projection.observedAt())
                    && "DETERMINISTIC_EVALUATION_FAILED".equals(projection.failureCode())
                    && projection.job() != null && projection.job().status() == JobStatus.FAILED) {
                    return List.of("RETRY", "RESCORE");
                }
                return sourceAvailable(projection)
                    ? List.of("RESCORE")
                    : List.of();
            }
            if (projection.status() == RunStatus.COMPLETED) {
                return sourceAvailable(projection)
                    ? List.of("EXPORT", "RESCORE")
                    : List.of();
            }
            if (projection.status() == RunStatus.CANCELLED) {
                return sourceAvailable(projection)
                    && projection.evaluationStarted()
                    ? List.of("RESCORE")
                    : List.of();
            }
            return List.of();
        }

        private static boolean sourceAvailable(StatusProjection projection) {
            return projection.sourceState() == SourceState.AVAILABLE;
        }
    }

    /**
     * Safe read model for the immutable evaluator publication that was frozen at
     * run start. It deliberately excludes prompt material and any provider
     * or row payload.
     */
    public record EvaluatorPlanResponse(
        UUID profileId,
        UUID profileFamilyId,
        long profileVersion,
        String publicationVersion,
        String executionPlanDigest,
        List<EvaluatorPlanBindingResponse> bindings
    ) {

        static EvaluatorPlanResponse from(EvaluatorPlanLineage value) {
            return value == null ? null : new EvaluatorPlanResponse(
                value.profileId(),
                value.profileFamilyId(),
                value.profileVersion(),
                value.publicationVersion(),
                value.executionPlanDigest(),
                value.bindings().stream()
                    .map(EvaluatorPlanBindingResponse::from)
                    .toList()
            );
        }
    }

    public record EvaluatorPlanBindingResponse(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String familyCode,
        String taskType
    ) {

        static EvaluatorPlanBindingResponse from(
            com.svedentsov.qa.pushquality.domain
                .PushEvaluationQueryContracts.EvaluatorPlanBinding
                value
        ) {
            return new EvaluatorPlanBindingResponse(
                value.evaluatorCode(),
                value.evaluatorVersionId(),
                value.evaluatorVersion(),
                value.familyCode(),
                value.taskType()
            );
        }
    }

    public record JobResponse(
        String status,
        int checkpointRowNumber,
        int attemptCount,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant nextAttemptAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant pauseRequestedAt,
        String failureCode
    ) {

        static JobResponse from(JobDiagnostic value) {
            return value == null ? null : new JobResponse(
                value.status().name(),
                value.checkpointRowNumber(),
                value.attemptCount(),
                value.nextAttemptAt(),
                value.pauseRequestedAt(),
                value.failureCode()
            );
        }
    }

    public record StateTransitionResponse(
        long sequenceNumber,
        String previousStatus,
        String newStatus,
        String reasonCode,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant occurredAt
    ) {

        static StateTransitionResponse from(StateTransition value) {
            return new StateTransitionResponse(
                value.sequenceNumber(),
                value.previousStatus() == null
                    ? null
                    : value.previousStatus().name(),
                value.newStatus().name(),
                value.reasonCode(),
                value.occurredAt()
            );
        }
    }

    public record RunCommandResponse(
        UUID runId,
        String command,
        String runStatus,
        String jobStatus,
        Integer checkpointRowNumber,
        String reasonCode,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant occurredAt,
        String statusUrl
    ) {

        public static RunCommandResponse from(CommandResult value) {
            return new RunCommandResponse(
                value.runId(),
                value.commandType().name(),
                value.runStatus().name(),
                value.jobStatus(),
                value.checkpointRowNumber(),
                value.reasonCode(),
                value.occurredAt(),
                "/api/v1/push-evaluations/" + value.runId()
            );
        }
    }

    public record PreflightResponse(
        String status,
        String encoding,
        String delimiter,
        List<String> headers,
        int totalRows,
        int previewRowLimit,
        List<Map<String, String>> previewRows,
        String inputSchemaVersion,
        List<String> requiredHeaders,
        List<String> ignoredHeaders,
        ColumnMappingResponse proposedColumnMapping,
        List<PreflightErrorResponse> errors
    ) {

        public static PreflightResponse from(Preflight value) {
            return new PreflightResponse(
                value.status().name(),
                value.encoding(),
                value.delimiter(),
                value.headers(),
                value.totalRows(),
                value.previewRowLimit(),
                value.previewRows(),
                value.inputSchema().schemaVersion(),
                value.inputSchema().requiredHeaders(),
                value.inputSchema().ignoredHeaders(),
                ColumnMappingResponse.from(
                    value.inputSchema().columnMapping()
                ),
                value.errors().stream().map(PreflightErrorResponse::from).toList()
            );
        }
    }

    public record ColumnMappingResponse(
        String id,
        String insightTitle,
        String insightDescription,
        String pushTitle,
        String pushText
    ) {

        static ColumnMappingResponse from(ColumnMapping value) {
            return new ColumnMappingResponse(
                value.id(),
                value.insightTitle(),
                value.insightDescription(),
                value.pushTitle(),
                value.pushText()
            );
        }
    }

    public record PreflightErrorResponse(String code, String field, String message) {

        static PreflightErrorResponse from(PreflightError value) {
            return new PreflightErrorResponse(value.code(), value.field(), value.message());
        }
    }

    private static String publicSourceState(SourceState value) {
        return value == SourceState.DELETED ? "EXPIRED" : value.name();
    }
}
