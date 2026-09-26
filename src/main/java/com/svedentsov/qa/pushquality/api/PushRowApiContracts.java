package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotRowsPage;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Request;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushRowApiContracts {

    private PushRowApiContracts() {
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
        Map<String, Long> effectiveVerdictCounts,
        Map<String, Long> severityCounts,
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
                rows.effectiveVerdictCounts(),
                rows.severityCounts(),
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
                rows.effectiveVerdictCounts(),
                rows.severityCounts(),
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
}
