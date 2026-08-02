package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.application.PushEvaluationApplicationService;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StateTransition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotRowsPage;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Request;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .SourceRowSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushEvaluationApi {

    private PushEvaluationApi() {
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
            return new EvaluationHistoryResponse(
                    value.projectId(),
                    value.page(),
                    value.size(),
                    value.totalItems(),
                    value.totalPages(),
                    value.items().stream()
                            .map(EvaluationHistoryItemResponse::from)
                            .toList()
            );
        }
    }

    public record EvaluationHistoryItemResponse(
            UUID runId,
            String sourceSha256,
            String sourceState,
            String status,
            double progress,
            int totalRows,
            int processedRows,
             long inputTokens,
             long outputTokens,
             long totalTokens,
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
                RunHistoryItem value
        ) {
            String apiBase = "/api/v1/push-evaluations/" + value.runId();
            return new EvaluationHistoryItemResponse(
                    value.runId(),
                    value.sourceSha256(),
                    publicSourceState(value.sourceState()),
                    value.status().name(),
                    value.progress(),
                    value.totalRows(),
                    value.processedRows(),
                     value.inputTokens(),
                     value.outputTokens(),
                     value.totalTokens(),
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
            @Valid @NotNull ColumnMappingRequest columnMapping,
            @NotNull UUID evaluationProfileId,
            @NotBlank String campaignType,
            @NotBlank String locale,
            @NotBlank String platform,
            @NotNull UUID providerProfileId,
            String campaignContext,
            UUID referenceSnapshotId
    ) {

        public StartRequest toDomain() {
            return new StartRequest(
                    columnMapping.toDomain(),
                    evaluationProfileId,
                    campaignType,
                    locale,
                    platform,
                    providerProfileId,
                    campaignContext,
                    referenceSnapshotId
            );
        }
    }

    public record ColumnMappingRequest(
            @NotBlank String userId,
            @NotBlank String title,
            @NotBlank String description
    ) {

        public ColumnMapping toDomain() {
            return new ColumnMapping(userId, title, description);
        }
    }

    public record EvaluationProfileOptionResponse(
            UUID id,
            UUID profileFamilyId,
            String name,
            int version,
            boolean defaultProfile,
            String aiMode,
            String calibrationState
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
                    value.aiMode(),
                    value.calibrationState()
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
            String sourceState,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant retentionDeadline,
            PreflightResponse preflight,
            List<PreflightErrorResponse> preflightErrors,
            boolean mappingReady,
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
            return from(projection, projection.preflight());
        }

        /**
         * Upload is the only response allowed to carry the bounded plaintext preview.
         * All lifecycle fields still come from the project-safe persisted projection.
         */
        public static EvaluationResponse fromUpload(
                StatusProjection projection,
                Preflight uploadPreflight
        ) {
            if (projection.status() != RunStatus.UPLOADED
                    || projection.evaluationStarted()) {
                throw new IllegalArgumentException(
                        "Upload response requires a never-started UPLOADED projection"
                );
            }
            return from(projection, uploadPreflight);
        }

        private static EvaluationResponse from(
                StatusProjection projection,
                Preflight responsePreflight
        ) {
            boolean startAllowed = projection.startAllowed();
            String base = "/api/v1/push-evaluations/" + projection.runId();
            return new EvaluationResponse(
                    projection.runId(),
                    projection.projectId(),
                    projection.status().name(),
                    projection.evaluationStarted(),
                    projection.startedAt(),
                    projection.sourceSha256(),
                    publicSourceState(projection.sourceState()),
                    projection.retentionDeadline(),
                    PreflightResponse.from(responsePreflight),
                    responsePreflight.errors().stream()
                            .map(PreflightErrorResponse::from)
                            .toList(),
                    responsePreflight.proposedColumnMapping() != null
                            && responsePreflight.proposedColumnMapping().complete(),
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

    public record JobResponse(
            String status,
            int checkpointRowNumber,
            int attemptCount,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant nextAttemptAt,
            String failureCode
    ) {

        static JobResponse from(JobDiagnostic value) {
            return value == null ? null : new JobResponse(
                    value.status().name(),
                    value.checkpointRowNumber(),
                    value.attemptCount(),
                    value.nextAttemptAt(),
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
                    rowResponses(value)
            );
        }

        public static RowsResponse from(
                SnapshotRowsPage value,
                PushSourceRowSummaryPage summaryPage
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
                    rowResponses(summaryPage)
            );
        }

        private static List<RowResponse> rowResponses(
                PushSourceRowSummaryPage page
        ) {
            RowsPage rows = page.rows();
            return java.util.stream.IntStream.range(
                            0,
                            rows.items().size()
                    )
                    .mapToObj(index -> RowResponse.from(
                            rows.runId(),
                            rows.items().get(index),
                            page.summaries().get(index)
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
            String maskedUserId,
            ContentProjection content,
            long rowVersion,
            long reviewVersion,
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            Integer latestRevisionNumber,
            String latestRevisionStatus,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant updatedAt,
            String detailUrl
    ) {

        static RowResponse from(
                UUID runId,
                RowItem value,
                SourceRowSummary summary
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
                    summary.maskedUserId(),
                    summary.content(),
                    value.rowVersion(),
                    value.reviewVersion(),
                    value.initialRowEvaluationId(),
                    value.latestRowEvaluationId(),
                    value.latestRevisionNumber(),
                    enumName(value.latestRevisionStatus()),
                    value.updatedAt(),
                    "/api/v1/push-evaluations/" + runId + "/rows/"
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
                    ColumnMappingResponse.from(value.proposedColumnMapping()),
                    value.errors().stream().map(PreflightErrorResponse::from).toList()
            );
        }
    }

    public record ColumnMappingResponse(String userId, String title, String description) {

        static ColumnMappingResponse from(ColumnMapping value) {
            return value == null ? null : new ColumnMappingResponse(
                    value.userId(),
                    value.title(),
                    value.description()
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
            return new CorrectedRunResponse(
                    value.runId(),
                    value.parentRunId(),
                    value.rootRunId(),
                    value.runType().name(),
                    "FULL_BATCH_SNAPSHOT",
                    value.changedOriginRowId(),
                    value.status().name(),
                    value.replay(),
                    "/api/v1/push-evaluations/" + value.runId()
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
            String statusUrl = "/api/v1/push-evaluations/"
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
            String base = "/api/v1/push-evaluations/" + job.runId()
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
                            ? "/api/v1/push-evaluations/" + job.runId()
                            + "/exports/" + job.id() + "/download"
                            : null
            );
        }
    }
}
