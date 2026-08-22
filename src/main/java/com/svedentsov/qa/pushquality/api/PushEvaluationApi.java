package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.application.PushEvaluationApplicationService;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StateTransition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.EvaluatorPlanLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotRowsPage;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Request;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushEvaluationApi {

    private PushEvaluationApi() {
    }

    public record EvaluatorSummaryResponse(
        UUID runId,
        int totalRows,
        int totalEvaluators,
        List<EvaluatorSummaryItemResponse> items
    ) {

        public static EvaluatorSummaryResponse from(EvaluatorSummary value) {
            return new EvaluatorSummaryResponse(
                value.runId(),
                value.totalRows(),
                value.totalEvaluators(),
                value.items().stream()
                    .map(EvaluatorSummaryItemResponse::from)
                    .toList()
            );
        }
    }

    public record EvaluatorSummaryItemResponse(
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        String scoreGroupId,
        String executionMechanism,
        int expectedRows,
        int observedRows,
        int scoredRows,
        int notApplicableRows,
        int failedRows,
        int missingRows,
        BigDecimal coveragePercent,
        BigDecimal averageScore,
        long inputTokens,
        long outputTokens,
        long processingDurationMillis,
        boolean usageAvailable,
        String status
    ) {

        private static EvaluatorSummaryItemResponse from(
            EvaluatorSummaryItem value
        ) {
            return new EvaluatorSummaryItemResponse(
                value.evaluatorCode(),
                value.evaluatorName(),
                value.evaluatorDescription(),
                value.familyCode(),
                value.scoreGroupId(),
                value.executionMechanism().name(),
                value.expectedRows(),
                value.observedRows(),
                value.scoredRows(),
                value.notApplicableRows(),
                value.failedRows(),
                value.missingRows(),
                value.coveragePercent(),
                value.averageScore(),
                value.inputTokens(),
                value.outputTokens(),
                value.processingDurationMillis(),
                value.usageAvailable(),
                value.status().name()
            );
        }
    }

    public record EvaluatorRowsResponse(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<EvaluatorRowResponse> items
    ) {

        public static EvaluatorRowsResponse from(
            EvaluatorRowsPage value,
            PushSourceRowSummaryPage summaries
        ) {
            if (!value.rows().equals(summaries.rows())) {
                throw new IllegalArgumentException(
                    "evaluator rows do not match source summaries"
                );
            }
            return new EvaluatorRowsResponse(
                value.rows().runId(),
                value.rows().page(),
                value.rows().size(),
                value.rows().totalItems(),
                value.rows().totalPages(),
                java.util.stream.IntStream.range(0, value.results().size())
                    .mapToObj(index -> EvaluatorRowResponse.from(
                        value.rows().runId(),
                        value.results().get(index),
                        summaries.summaries().get(index)
                    ))
                    .toList()
            );
        }
    }

    public record EvaluatorRowResponse(
        UUID rowId,
        UUID rowEvaluationId,
        int rowNumber,
        String id,
        ContentProjection content,
        String status,
        BigDecimal score,
        String reason,
        long inputTokens,
        long outputTokens,
        long processingDurationMillis,
        boolean usageAvailable,
        String detailUrl
    ) {

        private static EvaluatorRowResponse from(
            UUID runId,
            EvaluatorRowItem value,
            SourceRowSummary summary
        ) {
            if (!value.rowId().equals(summary.rowId())
                || !java.util.Objects.equals(
                    value.rowEvaluationId(),
                    summary.rowEvaluationId()
                )) {
                throw new IllegalArgumentException(
                    "evaluator row does not match source summary"
                );
            }
            return new EvaluatorRowResponse(
                value.rowId(),
                value.rowEvaluationId(),
                value.rowNumber(),
                summary.id(),
                summary.content(),
                value.status().name(),
                value.score(),
                value.reason(),
                value.inputTokens(),
                value.outputTokens(),
                value.processingDurationMillis(),
                value.usageAvailable(),
                "/api/v1/push-evaluations/" + runId
                    + "/rows/" + value.rowId()
            );
        }
    }

    public record TriageMatrixResponse(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        String statusCountScope,
        String attentionPolicyVersion,
        BigDecimal attentionScoreBelow,
        List<EvaluatorRowStatusCountResponse> statusCounts,
        List<TriageMatrixColumnResponse> columns,
        List<TriageMatrixRowResponse> items
    ) {

        public static TriageMatrixResponse from(
            TriageMatrixPage value,
            PushSourceRowSummaryPage summaries
        ) {
            if (!value.rows().equals(summaries.rows())) {
                throw new IllegalArgumentException(
                    "triage rows do not match source summaries"
                );
            }
            return new TriageMatrixResponse(
                value.rows().runId(),
                value.rows().page(),
                value.rows().size(),
                value.rows().totalItems(),
                value.rows().totalPages(),
                "PAGE_VISIBLE_EVALUATORS",
                "push-triage-attention-v1",
                BigDecimal.valueOf(95),
                value.statusCounts().stream()
                    .map(EvaluatorRowStatusCountResponse::from)
                    .toList(),
                value.columns().stream()
                    .map(TriageMatrixColumnResponse::from)
                    .toList(),
                java.util.stream.IntStream.range(0, value.items().size())
                    .mapToObj(index -> TriageMatrixRowResponse.from(
                        value.rows().runId(),
                        value.items().get(index),
                        summaries.summaries().get(index)
                    ))
                    .toList()
            );
        }
    }

    public record TriageMatrixColumnResponse(
        int evaluatorOrdinal,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        String scoreGroupId,
        int expectedRows,
        int observedRows,
        int scoredRows,
        int notApplicableRows,
        int failedRows,
        int missingRows,
        BigDecimal coveragePercent,
        BigDecimal averageScore,
        String status
    ) {

        private static TriageMatrixColumnResponse from(
            TriageMatrixColumn value
        ) {
            return new TriageMatrixColumnResponse(
                value.evaluatorOrdinal(),
                value.evaluatorCode(),
                value.evaluatorName(),
                value.evaluatorDescription(),
                value.familyCode(),
                value.scoreGroupId(),
                value.expectedRows(),
                value.observedRows(),
                value.scoredRows(),
                value.notApplicableRows(),
                value.failedRows(),
                value.missingRows(),
                value.coveragePercent(),
                value.averageScore(),
                value.status().name()
            );
        }
    }

    public record TriageMatrixCellResponse(
        int evaluatorOrdinal,
        String evaluatorCode,
        String resultPresence,
        String status,
        BigDecimal score,
        boolean hasEvidence
    ) {

        private static TriageMatrixCellResponse from(
            TriageMatrixCell value
        ) {
            return new TriageMatrixCellResponse(
                value.evaluatorOrdinal(),
                value.evaluatorCode(),
                value.resultPresence().name(),
                value.status().name(),
                value.score(),
                value.hasEvidence()
            );
        }
    }

    public record TriageMatrixRowResponse(
        RowResponse row,
        long attentionCount,
        BigDecimal worstNumericScore,
        List<TriageMatrixCellResponse> cells
    ) {

        private static TriageMatrixRowResponse from(
            UUID runId,
            TriageMatrixRow value,
            SourceRowSummary summary
        ) {
            return new TriageMatrixRowResponse(
                RowResponse.from(
                    runId,
                    value.row(),
                    summary,
                    "/api/v1"
                ),
                value.attentionCount(),
                value.worstNumericScore(),
                value.cells().stream()
                    .map(TriageMatrixCellResponse::from)
                    .toList()
            );
        }
    }

    public record AllEvaluatorRowsResponse(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<EvaluatorRowStatusCountResponse> statusCounts,
        List<AllEvaluatorRowResponse> items
    ) {

        public static AllEvaluatorRowsResponse from(
            AllEvaluatorRowsPage value,
            List<SourceRowSummary> summaries
        ) {
            Map<UUID, SourceRowSummary> summariesByRow = summaries.stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                    SourceRowSummary::rowId,
                    summary -> summary
                ));
            List<AllEvaluatorRowResponse> items = value.items().stream()
                .map(item -> {
                    SourceRowSummary summary = summariesByRow.get(item.rowId());
                    if (summary == null) {
                        throw new IllegalArgumentException(
                            "all-evaluator row has no source summary"
                        );
                    }
                    return AllEvaluatorRowResponse.from(
                        value.runId(),
                        item,
                        summary
                    );
                })
                .toList();
            return new AllEvaluatorRowsResponse(
                value.runId(),
                value.page(),
                value.size(),
                value.totalItems(),
                value.totalPages(),
                value.statusCounts().stream()
                    .map(EvaluatorRowStatusCountResponse::from)
                    .toList(),
                items
            );
        }
    }

    public record EvaluatorRowStatusCountResponse(
        String status,
        long count
    ) {

        public static EvaluatorRowStatusCountResponse from(
            EvaluatorRowStatusCount value
        ) {
            return new EvaluatorRowStatusCountResponse(
                value.status().name(),
                value.count()
            );
        }
    }

    public record AllEvaluatorRowResponse(
        UUID rowId,
        UUID rowEvaluationId,
        int rowNumber,
        String id,
        ContentProjection content,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        String status,
        BigDecimal score,
        String reason,
        long evaluatorGroupCount,
        BigDecimal evaluatorGroupAverageScore,
        long rowGroupCount,
        BigDecimal rowScore,
        String detailUrl
    ) {

        private static AllEvaluatorRowResponse from(
            UUID runId,
            AllEvaluatorRowItem value,
            SourceRowSummary summary
        ) {
            if (!value.rowId().equals(summary.rowId())
                || !java.util.Objects.equals(
                    value.rowEvaluationId(),
                    summary.rowEvaluationId()
                )) {
                throw new IllegalArgumentException(
                    "all-evaluator row does not match source summary"
                );
            }
            return new AllEvaluatorRowResponse(
                value.rowId(),
                value.rowEvaluationId(),
                value.rowNumber(),
                summary.id(),
                summary.content(),
                value.evaluatorCode(),
                value.evaluatorName(),
                value.evaluatorDescription(),
                value.familyCode(),
                value.status().name(),
                value.score(),
                value.reason(),
                value.evaluatorGroupCount(),
                value.evaluatorGroupAverageScore(),
                value.rowGroupCount(),
                value.rowScore(),
                "/api/v1/push-evaluations/" + runId
                    + "/rows/" + value.rowId()
            );
        }
    }

    public record EvaluationProjectOptionResponse(UUID id, String name) {

        public static EvaluationProjectOptionResponse from(
            PushEvaluationApplicationService.ProjectOption option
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

    public record RowsResponse(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        Long runDecisionVersion,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant reviewCutoff,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant dataWatermark,
        String filtersFingerprint,
        Map<String, Object> appliedFilters,
        String snapshotTokenHashReference,
        Boolean isCurrent,
        List<RowResponse> items
    ) {

        public static RowsResponse from(PushSourceRowSummaryPage value) {
            return from(value, "/api/v1");
        }

        private static RowsResponse from(
            PushSourceRowSummaryPage value,
            String apiPrefix
        ) {
            RowsPage rows = value.rows();
            return new RowsResponse(
                rows.runId(),
                rows.page(),
                rows.size(),
                rows.totalItems(),
                rows.totalPages(),
                null,
                null,
                null,
                null,
                Map.of(),
                null,
                null,
                rowResponses(value, apiPrefix)
            );
        }

        public static RowsResponse from(
            SnapshotRowsPage value,
            PushSourceRowSummaryPage summaryPage
        ) {
            return from(value, summaryPage, "/api/v1");
        }

        private static RowsResponse from(
            SnapshotRowsPage value,
            PushSourceRowSummaryPage summaryPage,
            String apiPrefix
        ) {
            RowsPage rows = value.rows();
            if (!summaryPage.rows().equals(rows)) {
                throw new IllegalArgumentException(
                    "summary page does not belong to the snapshot"
                );
            }
            return new RowsResponse(
                rows.runId(),
                rows.page(),
                rows.size(),
                rows.totalItems(),
                rows.totalPages(),
                value.runDecisionVersion(),
                value.reviewCutoff(),
                value.dataWatermark(),
                value.filtersFingerprint(),
                value.appliedFilters(),
                value.snapshotTokenHashReference(),
                value.current(),
                rowResponses(summaryPage, apiPrefix)
            );
        }

        private static List<RowResponse> rowResponses(
            PushSourceRowSummaryPage page,
            String apiPrefix
        ) {
            RowsPage rows = page.rows();
            return java.util.stream.IntStream.range(
                    0,
                    rows.items().size()
                )
                .mapToObj(index -> RowResponse.from(
                    rows.runId(),
                    rows.items().get(index),
                    page.summaries().get(index),
                    apiPrefix
                ))
                .toList();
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

    public record RowResponse(
        UUID rowId,
        int rowNumber,
        String systemVerdict,
        String effectiveVerdict,
        java.math.BigDecimal qualityScore,
        String maxSeverity,
        boolean requiresHumanReview,
        UUID clusterId,
        int clusterSize,
        boolean semanticNearDuplicate,
        String semanticState,
        String reviewState,
        String sourceState,
        String contentVisibility,
        String id,
        ContentProjection content,
        long rowVersion,
        long reviewVersion,
        UUID initialRowEvaluationId,
        UUID latestRowEvaluationId,
        Integer latestRevisionNumber,
        String latestRevisionStatus,
        long inputTokens,
        long outputTokens,
        long processingDurationMillis,
        int completedChecks,
        int totalChecks,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant updatedAt,
        String detailUrl
    ) {

        static RowResponse from(
            UUID runId,
            RowItem value,
            SourceRowSummary summary,
            String apiPrefix
        ) {
            if (!value.rowId().equals(summary.rowId())
                || !java.util.Objects.equals(
                value.latestRowEvaluationId(),
                summary.rowEvaluationId()
            )) {
                throw new IllegalArgumentException(
                    "row summary identity does not match"
                );
            }
            return new RowResponse(
                value.rowId(),
                value.rowNumber(),
                enumName(value.systemVerdict()),
                enumName(value.effectiveVerdict()),
                value.qualityScore(),
                enumName(value.maxSeverity()),
                value.requiresHumanReview(),
                value.clusterId(),
                value.clusterSize(),
                value.semanticNearDuplicate(),
                value.semanticState().name(),
                value.reviewState().name(),
                publicSourceState(summary.sourceState()),
                summary.contentVisibility().name(),
                summary.id(),
                summary.content(),
                value.rowVersion(),
                value.reviewVersion(),
                value.initialRowEvaluationId(),
                value.latestRowEvaluationId(),
                value.latestRevisionNumber(),
                enumName(value.latestRevisionStatus()),
                value.inputTokens(),
                value.outputTokens(),
                value.processingDurationMillis(),
                value.completedChecks(),
                value.totalChecks(),
                value.updatedAt(),
                apiPrefix + "/push-evaluations/" + runId + "/rows/"
                    + value.rowId()
            );
        }
    }

    private static String publicSourceState(SourceState value) {
        return value == SourceState.DELETED ? "EXPIRED" : value.name();
    }

    private static String enumName(Enum<?> value) {
        return value == null ? null : value.name();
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

    public record CorrectedExportRequest(
        @NotBlank String format,
        @NotEmpty List<@Valid CorrectedExportSelectionRequest> selections
    ) {

        public List<ExportSelection> toDomain() {
            if (!"corrected_csv".equalsIgnoreCase(format.trim())) {
                throw new IllegalArgumentException(
                    "Only corrected_csv durable export is supported"
                );
            }
            return selections.stream()
                .map(CorrectedExportSelectionRequest::toDomain)
                .toList();
        }
    }

    public record RowReviewRequest(
        @NotBlank String action,
        UUID findingId,
        @NotBlank String reason,
        String manualDraftHash
    ) {

        public ReviewAction reviewAction() {
            try {
                return ReviewAction.valueOf(
                    action.trim().toUpperCase(java.util.Locale.ROOT)
                );
            } catch (RuntimeException error) {
                throw new IllegalArgumentException(
                    "Unsupported Push Quality review action"
                );
            }
        }
    }

    public record RowEvaluationRequest(
        @NotBlank String mode,
        @NotBlank String semanticCachePolicy,
        String title,
        String description,
        String insightTitle,
        String insightDescription,
        @NotBlank String reason
    ) {

        public Request toDomain() {
            try {
                return new Request(
                    EvaluationMode.valueOf(
                        mode.trim().toUpperCase(
                            java.util.Locale.ROOT
                        )
                    ),
                    SemanticCachePolicy.valueOf(
                        semanticCachePolicy.trim().toUpperCase(
                            java.util.Locale.ROOT
                        )
                    ),
                    title,
                    description,
                    insightTitle,
                    insightDescription,
                    reason
                );
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException(
                    "Unsupported Push Quality row evaluation request",
                    error
                );
            }
        }
    }

    public record CorrectedRunRequest(
        @NotNull UUID rowEvaluationId,
        @NotBlank @Size(max = 1_000) String reason
    ) {

        public com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
            .Request toDomain() {
            return new com.svedentsov.qa.pushquality.domain
                .PushCorrectedRunContracts.Request(
                rowEvaluationId,
                reason
            );
        }
    }

    public record CorrectedRunResponse(
        UUID runId,
        UUID parentRunId,
        UUID rootRunId,
        String runType,
        String evaluationScope,
        UUID changedOriginRowId,
        String status,
        boolean replayed,
        String statusUrl
    ) {

        public static CorrectedRunResponse from(CreatedRun value) {
            return from(value, "/api/v1");
        }

        private static CorrectedRunResponse from(
            CreatedRun value,
            String apiPrefix
        ) {
            return new CorrectedRunResponse(
                value.runId(),
                value.parentRunId(),
                value.rootRunId(),
                value.runType().name(),
                "FULL_BATCH_SNAPSHOT",
                value.changedOriginRowId(),
                value.status().name(),
                value.replay(),
                apiPrefix + "/push-evaluations/" + value.runId()
            );
        }
    }

    public record RowEvaluationResponse(
        UUID rowEvaluationId,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID originRowId,
        UUID parentRowEvaluationId,
        int revisionNumber,
        String status,
        boolean contributesToBatchVerdict,
        String semanticCachePolicy,
        String cacheStatus,
        String statusUrl,
        String etag
    ) {

        public static RowEvaluationResponse from(Resource value) {
            return from(value, "/api/v1");
        }

        private static RowEvaluationResponse from(
            Resource value,
            String apiPrefix
        ) {
            String statusUrl = apiPrefix + "/push-evaluations/"
                + value.sourceRunId() + "/rows/"
                + value.sourceRowId() + "/evaluations/"
                + value.rowEvaluationId();
            return new RowEvaluationResponse(
                value.rowEvaluationId(),
                value.sourceRunId(),
                value.sourceRowId(),
                value.originRowId(),
                value.parentRowEvaluationId(),
                value.revisionNumber(),
                value.status().name(),
                value.contributesToBatchVerdict(),
                value.semanticCachePolicy().name(),
                value.cacheStatus().name(),
                statusUrl,
                value.etag()
            );
        }
    }

    public record CorrectedExportSelectionRequest(
        @NotNull UUID rowId,
        @NotNull UUID rowEvaluationId
    ) {

        ExportSelection toDomain() {
            return new ExportSelection(rowId, rowEvaluationId);
        }
    }

    public record ExportCreatedResponse(
        UUID exportId,
        String status,
        String downloadToken,
        String statusUrl,
        String downloadUrl
    ) {

        public static ExportCreatedResponse from(
            ExportJob job,
            String downloadToken
        ) {
            return from(job, downloadToken, "/api/v1");
        }

        private static ExportCreatedResponse from(
            ExportJob job,
            String downloadToken,
            String apiPrefix
        ) {
            String base = apiPrefix + "/push-evaluations/" + job.runId()
                + "/exports/" + job.id();
            return new ExportCreatedResponse(
                job.id(),
                job.status().name(),
                downloadToken,
                base,
                job.status() == ExportStatus.EXPIRED
                    ? null
                    : base + "/download"
            );
        }
    }

    public record ExportStatusResponse(
        UUID exportId,
        UUID runId,
        String exportType,
        String status,
        String selectionFingerprint,
        String reportFingerprint,
        long artifactBytes,
        int rowCount,
        String failureCode,
        Map<String, Object> manifestMetadata,
        int attemptCount,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant completedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant expiresAt,
        String downloadUrl
    ) {

        public static ExportStatusResponse from(ExportJob job) {
            return from(job, "/api/v1");
        }

        private static ExportStatusResponse from(
            ExportJob job,
            String apiPrefix
        ) {
            return new ExportStatusResponse(
                job.id(),
                job.runId(),
                job.type().name(),
                job.status().name(),
                job.selectionFingerprint(),
                job.reportFingerprint(),
                job.artifactBytes(),
                job.rowCount(),
                job.failureCode(),
                job.manifestMetadata(),
                job.attemptCount(),
                job.createdAt(),
                job.completedAt(),
                job.expiresAt(),
                job.status() == ExportStatus.COMPLETED
                    ? apiPrefix + "/push-evaluations/" + job.runId()
                      + "/exports/" + job.id() + "/download"
                    : null
            );
        }
    }
}
