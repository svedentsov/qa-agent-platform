package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.RowResponse;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushEvaluatorResultsApiContracts {

    private PushEvaluatorResultsApiContracts() {
    }

    public record EvaluatorSummaryResponse(
        UUID runId,
        int totalRows,
        int totalEvaluators,
        String blockedRowsCompleteness,
        List<EvaluatorSummaryItemResponse> items
    ) {

        public static EvaluatorSummaryResponse from(EvaluatorSummary value) {
            return new EvaluatorSummaryResponse(
                value.runId(),
                value.totalRows(),
                value.totalEvaluators(),
                value.blockedRowsCompleteness().name(),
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
        Integer blockedRows,
        String status,
        EvaluatorRerunSummaryResponse latestRerun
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
                value.blockedRows(),
                value.status().name(),
                EvaluatorRerunSummaryResponse.from(value.latestRerun())
            );
        }
    }

    public record EvaluatorRerunSummaryResponse(
        UUID operationId,
        String status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt
    ) {

        private static EvaluatorRerunSummaryResponse from(
            EvaluatorRerunSummary value
        ) {
            return value == null ? null : new EvaluatorRerunSummaryResponse(
                value.operationId(),
                value.status().name(),
                value.targetCount(),
                value.completedCount(),
                value.failedCount(),
                value.completedAt()
            );
        }
    }

    public record EvaluatorRerunRowResponse(
        UUID operationId,
        String status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt,
        JsonNode result
    ) {

        private static EvaluatorRerunRowResponse from(
            EvaluatorRerunRow value
        ) {
            return value == null ? null : new EvaluatorRerunRowResponse(
                value.operationId(),
                value.status().name(),
                value.targetCount(),
                value.completedCount(),
                value.failedCount(),
                value.completedAt(),
                value.result()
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
        BigDecimal effectiveFormulaWeight,
        long llmCalls,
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
                value.effectiveFormulaWeight(),
                value.llmCalls(),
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
        String detailUrl,
        EvaluatorRerunRowResponse latestRerun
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
                    + "/rows/" + value.rowId(),
                EvaluatorRerunRowResponse.from(value.latestRerun())
            );
        }
    }
}
