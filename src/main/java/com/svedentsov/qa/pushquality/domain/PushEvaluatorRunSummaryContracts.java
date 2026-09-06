package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Run-scoped, privacy-safe aggregates for the evaluator results table.
 */
public final class PushEvaluatorRunSummaryContracts {

    private PushEvaluatorRunSummaryContracts() {
    }

    public enum EvaluatorSummaryStatus {
        COMPLETED,
        PARTIAL,
        NOT_CALCULATED
    }

    /** Completeness of persisted per-row blocking attribution. */
    public enum BlockedRowsCompleteness {
        COMPLETE,
        PARTIAL,
        UNAVAILABLE
    }

    public enum EvaluatorRowStatus {
        COMPLETED,
        ABSTAINED,
        SKIPPED,
        UNAVAILABLE,
        FAILED,
        NOT_CALCULATED
    }

    public enum EvaluatorRerunStatus {
        QUEUED,
        RUNNING,
        COMPLETED,
        PARTIAL,
        FAILED
    }

    public record EvaluatorRerunSummary(
        UUID operationId,
        EvaluatorRerunStatus status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt
    ) {

        public EvaluatorRerunSummary {
            operationId = Objects.requireNonNull(operationId, "operationId");
            status = Objects.requireNonNull(status, "status");
            validateRerunCounts(targetCount, completedCount, failedCount);
        }
    }

    public record EvaluatorRerunRow(
        UUID operationId,
        EvaluatorRerunStatus status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt,
        JsonNode result
    ) {

        public EvaluatorRerunRow {
            operationId = Objects.requireNonNull(operationId, "operationId");
            status = Objects.requireNonNull(status, "status");
            validateRerunCounts(targetCount, completedCount, failedCount);
            result = result == null ? null : result.deepCopy();
        }
    }

    public record EvaluatorRowStatusCount(
        EvaluatorRowStatus status,
        long count
    ) {

        public EvaluatorRowStatusCount {
            status = Objects.requireNonNull(status, "status");
            if (count < 0) {
                throw new IllegalArgumentException(
                    "evaluator row status count must not be negative"
                );
            }
        }
    }

    public record EvaluatorRowItem(
        UUID rowId,
        UUID rowEvaluationId,
        int rowNumber,
        EvaluatorRowStatus status,
        BigDecimal score,
        String reason,
        BigDecimal effectiveFormulaWeight,
        long llmCalls,
        long inputTokens,
        long outputTokens,
        long processingDurationMillis,
        boolean usageAvailable
    ) {

        public EvaluatorRowItem {
            rowId = Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            status = Objects.requireNonNull(status, "status");
            score = score == null
                ? null
                : bounded(
                    score,
                    "score",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            reason = optional(reason, "reason", 4_000);
            if (status != EvaluatorRowStatus.COMPLETED
                && (score != null || reason != null)) {
                throw new IllegalArgumentException(
                    "unfinished evaluator row cannot carry score or reason"
                );
            }
            if (inputTokens < 0
                || outputTokens < 0
                || processingDurationMillis < 0) {
                throw new IllegalArgumentException(
                    "evaluator row usage must not be negative"
                );
            }
        }
    }

    public record EvaluatorSummaryItem(
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        String scoreGroupId,
        ExecutionMechanism executionMechanism,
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
        EvaluatorSummaryStatus status,
        EvaluatorRerunSummary latestRerun
    ) {

        public EvaluatorSummaryItem {
            evaluatorCode = required(evaluatorCode, "evaluatorCode", 120);
            evaluatorName = required(evaluatorName, "evaluatorName", 200);
            evaluatorDescription = optional(
                evaluatorDescription,
                "evaluatorDescription",
                2_000
            );
            familyCode = required(familyCode, "familyCode", 120);
            scoreGroupId = required(scoreGroupId, "scoreGroupId", 120);
            executionMechanism = Objects.requireNonNull(
                executionMechanism,
                "executionMechanism"
            );
            if (expectedRows < 0
                || observedRows < 0
                || scoredRows < 0
                || notApplicableRows < 0
                || failedRows < 0
                || missingRows < 0
                || observedRows > expectedRows
                || scoredRows + notApplicableRows + failedRows > observedRows
                || missingRows != expectedRows - observedRows) {
                throw new IllegalArgumentException(
                    "evaluator run summary counters are inconsistent"
                );
            }
            coveragePercent = bounded(
                coveragePercent,
                "coveragePercent",
                BigDecimal.ZERO,
                BigDecimal.valueOf(100)
            );
            averageScore = averageScore == null
                ? null
                : bounded(
                    averageScore,
                    "averageScore",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            if (inputTokens < 0
                || outputTokens < 0
                || processingDurationMillis < 0) {
                throw new IllegalArgumentException(
                    "evaluator run summary usage must not be negative"
                );
            }
            if (blockedRows != null
                && (blockedRows < 0 || blockedRows > expectedRows)) {
                throw new IllegalArgumentException(
                    "blocked row count must be within expected rows"
                );
            }
            status = Objects.requireNonNull(status, "status");
        }
    }

    public record EvaluatorSummary(
        UUID runId,
        int totalRows,
        int totalEvaluators,
        BlockedRowsCompleteness blockedRowsCompleteness,
        List<EvaluatorSummaryItem> items
    ) {

        public EvaluatorSummary {
            runId = Objects.requireNonNull(runId, "runId");
            if (totalRows < 0 || totalEvaluators < 0) {
                throw new IllegalArgumentException(
                    "evaluator run summary totals must not be negative"
                );
            }
            blockedRowsCompleteness = Objects.requireNonNull(
                blockedRowsCompleteness,
                "blockedRowsCompleteness"
            );
            items = List.copyOf(items == null ? List.of() : items);
            if (items.size() != totalEvaluators
                || items.stream()
                .map(EvaluatorSummaryItem::evaluatorCode)
                .distinct()
                .count() != items.size()) {
                throw new IllegalArgumentException(
                    "evaluator run summary items must match unique total"
                );
            }
        }
    }

    public record EvaluatorRowsPage(
        RowsPage rows,
        List<EvaluatorRowItem> results
    ) {

        public EvaluatorRowsPage {
            rows = Objects.requireNonNull(rows, "rows");
            results = List.copyOf(results == null ? List.of() : results);
            if (rows.items().size() != results.size()) {
                throw new IllegalArgumentException(
                    "evaluator result count does not match rows page"
                );
            }
            for (int index = 0; index < results.size(); index++) {
                var row = rows.items().get(index);
                var result = results.get(index);
                if (!row.rowId().equals(result.rowId())
                    || row.rowNumber() != result.rowNumber()
                    || !Objects.equals(
                        row.latestRowEvaluationId(),
                        result.rowEvaluationId()
                    )) {
                    throw new IllegalArgumentException(
                        "evaluator result identity does not match rows page"
                    );
                }
            }
        }
    }

    /**
     * Whitelisted ordering dimensions for the complete row/evaluator matrix.
     * Source-content fields are resolved only after authorization and are
     * never copied into a plaintext database sort index.
     */
    public enum AllEvaluatorRowsSortField {
        ROW_NUMBER(false),
        TITLE(true),
        DESCRIPTION(true),
        INSIGHT_TITLE(true),
        INSIGHT_DESCRIPTION(true),
        USER_ID(false),
        EVALUATOR_NAME(false),
        FAMILY_CODE(false),
        STATUS(false),
        SCORE(false),
        EVALUATOR_GROUP_SCORE(false),
        ROW_SCORE(false),
        REASON(false),
        EVALUATOR_CODE(false),
        EVALUATOR_DESCRIPTION(false);

        private final boolean sourceContent;

        AllEvaluatorRowsSortField(boolean sourceContent) {
            this.sourceContent = sourceContent;
        }

        public boolean requiresSourceContent() {
            return sourceContent;
        }
    }

    public enum TriageResultPresence {
        PRESENT,
        ABSENT
    }

    /**
     * One evaluator column in the row-paged triage matrix. The ordinal follows
     * the immutable evaluator publication frozen into the run snapshot.
     */
    public record TriageMatrixColumn(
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
        EvaluatorSummaryStatus status
    ) {

        public TriageMatrixColumn {
            if (evaluatorOrdinal < 1) {
                throw new IllegalArgumentException(
                    "evaluatorOrdinal must be positive"
                );
            }
            evaluatorCode = required(evaluatorCode, "evaluatorCode", 120);
            evaluatorName = required(evaluatorName, "evaluatorName", 200);
            evaluatorDescription = optional(
                evaluatorDescription,
                "evaluatorDescription",
                2_000
            );
            familyCode = required(familyCode, "familyCode", 120);
            scoreGroupId = required(scoreGroupId, "scoreGroupId", 120);
            if (expectedRows < 0
                || observedRows < 0
                || scoredRows < 0
                || notApplicableRows < 0
                || failedRows < 0
                || missingRows < 0
                || observedRows > expectedRows
                || scoredRows + notApplicableRows + failedRows > observedRows
                || missingRows != expectedRows - observedRows) {
                throw new IllegalArgumentException(
                    "triage evaluator counters are inconsistent"
                );
            }
            coveragePercent = bounded(
                coveragePercent,
                "coveragePercent",
                BigDecimal.ZERO,
                BigDecimal.valueOf(100)
            );
            averageScore = averageScore == null
                ? null
                : bounded(
                    averageScore,
                    "averageScore",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            status = Objects.requireNonNull(status, "status");
        }
    }

    /** Compact cell payload; reason and evidence remain in the row detail. */
    public record TriageMatrixCell(
        int evaluatorOrdinal,
        String evaluatorCode,
        TriageResultPresence resultPresence,
        EvaluatorRowStatus status,
        BigDecimal score,
        boolean hasEvidence
    ) {

        public TriageMatrixCell {
            if (evaluatorOrdinal < 1) {
                throw new IllegalArgumentException(
                    "evaluatorOrdinal must be positive"
                );
            }
            evaluatorCode = required(evaluatorCode, "evaluatorCode", 120);
            resultPresence = Objects.requireNonNull(
                resultPresence,
                "resultPresence"
            );
            status = Objects.requireNonNull(status, "status");
            score = score == null
                ? null
                : bounded(
                    score,
                    "score",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            if (status != EvaluatorRowStatus.COMPLETED && score != null) {
                throw new IllegalArgumentException(
                    "unfinished triage cell cannot carry score"
                );
            }
            if (resultPresence == TriageResultPresence.ABSENT
                && (status != EvaluatorRowStatus.NOT_CALCULATED
                || score != null || hasEvidence)) {
                throw new IllegalArgumentException(
                    "absent triage result must stay not-calculated"
                );
            }
        }
    }

    public record TriageMatrixRow(
        RowItem row,
        long attentionCount,
        BigDecimal worstNumericScore,
        List<TriageMatrixCell> cells
    ) {

        public TriageMatrixRow {
            row = Objects.requireNonNull(row, "row");
            if (attentionCount < 0) {
                throw new IllegalArgumentException(
                    "attentionCount must not be negative"
                );
            }
            worstNumericScore = worstNumericScore == null
                ? null
                : bounded(
                    worstNumericScore,
                    "worstNumericScore",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            cells = List.copyOf(cells == null ? List.of() : cells);
            if (cells.stream()
                .map(TriageMatrixCell::evaluatorCode)
                .distinct()
                .count() != cells.size()) {
                throw new IllegalArgumentException(
                    "triage row contains duplicate evaluator cells"
                );
            }
        }
    }

    /**
     * A server-paged matrix whose page boundary is expressed in source rows,
     * never in flattened row/evaluator pairs.
     */
    public record TriageMatrixPage(
        RowsPage rows,
        List<EvaluatorRowStatusCount> statusCounts,
        List<TriageMatrixColumn> columns,
        List<TriageMatrixRow> items
    ) {

        public TriageMatrixPage {
            rows = Objects.requireNonNull(rows, "rows");
            statusCounts = List.copyOf(
                statusCounts == null
                    ? zeroEvaluatorRowStatusCounts()
                    : statusCounts
            );
            java.util.EnumSet<EvaluatorRowStatus> missingStatuses =
                java.util.EnumSet.allOf(EvaluatorRowStatus.class);
            for (EvaluatorRowStatusCount statusCount : statusCounts) {
                if (!missingStatuses.remove(statusCount.status())) {
                    throw new IllegalArgumentException(
                        "duplicate triage status count"
                    );
                }
            }
            if (!missingStatuses.isEmpty()) {
                throw new IllegalArgumentException(
                    "triage statusCounts must cover every status"
                );
            }
            columns = List.copyOf(columns == null ? List.of() : columns);
            if (columns.stream()
                .map(TriageMatrixColumn::evaluatorCode)
                .distinct()
                .count() != columns.size()) {
                throw new IllegalArgumentException(
                    "triage columns must be unique"
                );
            }
            items = List.copyOf(items == null ? List.of() : items);
            if (items.size() != rows.items().size()) {
                throw new IllegalArgumentException(
                    "triage items must match the source row page"
                );
            }
            for (int index = 0; index < items.size(); index++) {
                TriageMatrixRow item = items.get(index);
                if (!item.row().equals(rows.items().get(index))) {
                    throw new IllegalArgumentException(
                        "triage row order must match the source page"
                    );
                }
                if (item.cells().size() != columns.size()) {
                    throw new IllegalArgumentException(
                        "triage row must contain every visible evaluator"
                    );
                }
                for (int columnIndex = 0;
                     columnIndex < columns.size();
                     columnIndex++) {
                    TriageMatrixColumn column = columns.get(columnIndex);
                    TriageMatrixCell cell = item.cells().get(columnIndex);
                    if (cell.evaluatorOrdinal() != column.evaluatorOrdinal()
                        || !cell.evaluatorCode().equals(
                            column.evaluatorCode()
                        )) {
                        throw new IllegalArgumentException(
                            "triage cells must follow frozen column order"
                        );
                    }
                }
            }
        }
    }

    /** One ordered, whitelisted dimension in a multi-column row sort. */
    public record AllEvaluatorRowsSortOrder(
        AllEvaluatorRowsSortField field,
        boolean descending
    ) {

        public AllEvaluatorRowsSortOrder {
            field = Objects.requireNonNull(field, "field");
        }
    }

    /**
     * One flattened source-row/evaluator result used by the complete audit
     * matrix. The binding ordinal is kept in the domain contract so the
     * server can guarantee the same evaluator order as the frozen run plan.
     */
    public record AllEvaluatorRowItem(
        UUID rowId,
        UUID rowEvaluationId,
        int rowNumber,
        int evaluatorOrdinal,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        EvaluatorRowStatus status,
        BigDecimal score,
        String reason,
        long evaluatorGroupCount,
        BigDecimal evaluatorGroupAverageScore,
        long rowGroupCount,
        BigDecimal rowScore,
        EvaluatorRerunRow latestRerun
    ) {

        public AllEvaluatorRowItem {
            rowId = Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            if (evaluatorOrdinal < 1) {
                throw new IllegalArgumentException(
                    "evaluatorOrdinal must be positive"
                );
            }
            evaluatorCode = required(evaluatorCode, "evaluatorCode", 120);
            evaluatorName = required(evaluatorName, "evaluatorName", 200);
            evaluatorDescription = optional(
                evaluatorDescription,
                "evaluatorDescription",
                2_000
            );
            familyCode = required(familyCode, "familyCode", 120);
            status = Objects.requireNonNull(status, "status");
            score = score == null
                ? null
                : bounded(
                    score,
                    "score",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            reason = optional(reason, "reason", 4_000);
            if (evaluatorGroupCount < 1 || rowGroupCount < 1) {
                throw new IllegalArgumentException(
                    "all-evaluator group counts must be positive"
                );
            }
            evaluatorGroupAverageScore = evaluatorGroupAverageScore == null
                ? null
                : bounded(
                    evaluatorGroupAverageScore,
                    "evaluatorGroupAverageScore",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            rowScore = rowScore == null
                ? null
                : bounded(
                    rowScore,
                    "rowScore",
                    BigDecimal.ZERO,
                    BigDecimal.valueOf(100)
                );
            if (status != EvaluatorRowStatus.COMPLETED
                && (score != null || reason != null)) {
                throw new IllegalArgumentException(
                    "unfinished evaluator row cannot carry score or reason"
                );
            }
        }
    }

    /**
     * Server-paged flattened matrix covering every source row and every
     * evaluator frozen into the run profile, including missing results.
     */
    public record AllEvaluatorRowsPage(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<EvaluatorRowStatusCount> statusCounts,
        List<AllEvaluatorRowItem> items
    ) {

        public AllEvaluatorRowsPage(
            UUID runId,
            int page,
            int size,
            long totalItems,
            long totalPages,
            List<AllEvaluatorRowItem> items
        ) {
            this(
                runId,
                page,
                size,
                totalItems,
                totalPages,
                zeroEvaluatorRowStatusCounts(),
                items
            );
        }

        public AllEvaluatorRowsPage {
            runId = Objects.requireNonNull(runId, "runId");
            if (page < 0) {
                throw new IllegalArgumentException("page must be zero-based");
            }
            if (size < 1 || size > 200) {
                throw new IllegalArgumentException(
                    "size must be between one and 200"
                );
            }
            if (totalItems < 0) {
                throw new IllegalArgumentException(
                    "totalItems must not be negative"
                );
            }
            long expectedPages = totalItems / size
                + (totalItems % size == 0 ? 0 : 1);
            if (totalPages != expectedPages) {
                throw new IllegalArgumentException(
                    "totalPages does not match totalItems"
                );
            }
            statusCounts = List.copyOf(
                statusCounts == null
                    ? zeroEvaluatorRowStatusCounts()
                    : statusCounts
            );
            java.util.EnumSet<EvaluatorRowStatus> missingStatuses =
                java.util.EnumSet.allOf(EvaluatorRowStatus.class);
            for (EvaluatorRowStatusCount statusCount : statusCounts) {
                if (!missingStatuses.remove(statusCount.status())) {
                    throw new IllegalArgumentException(
                        "duplicate evaluator row status count"
                    );
                }
            }
            if (!missingStatuses.isEmpty()) {
                throw new IllegalArgumentException(
                    "statusCounts must cover every evaluator row status"
                );
            }
            items = List.copyOf(items == null ? List.of() : items);
            if (items.size() > size || items.size() > totalItems) {
                throw new IllegalArgumentException(
                    "invalid all-evaluator page item count"
                );
            }
            java.util.Set<String> identities = new java.util.HashSet<>();
            java.util.Map<UUID, Integer> rowNumbers = new java.util.HashMap<>();
            for (AllEvaluatorRowItem current : items) {
                Integer previousRowNumber = rowNumbers.putIfAbsent(
                    current.rowId(),
                    current.rowNumber()
                );
                if (previousRowNumber != null
                    && previousRowNumber != current.rowNumber()) {
                    throw new IllegalArgumentException(
                        "all-evaluator row number is inconsistent"
                    );
                }
                String identity = current.rowId() + "\u0000"
                    + current.evaluatorCode();
                if (!identities.add(identity)) {
                    throw new IllegalArgumentException(
                        "all-evaluator page contains a duplicate result"
                    );
                }
            }
        }
    }

    private static List<EvaluatorRowStatusCount>
    zeroEvaluatorRowStatusCounts() {
        return java.util.Arrays.stream(EvaluatorRowStatus.values())
            .map(status -> new EvaluatorRowStatusCount(status, 0))
            .toList();
    }

    private static String required(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = optional(value, field, maxLength);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static String optional(
        String value,
        String field,
        int maxLength
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static BigDecimal bounded(
        BigDecimal value,
        String field,
        BigDecimal minimum,
        BigDecimal maximum
    ) {
        Objects.requireNonNull(value, field);
        if (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " is out of range");
        }
        return value;
    }

    private static void validateRerunCounts(
        int targetCount,
        int completedCount,
        int failedCount
    ) {
        if (targetCount < 1
            || completedCount < 0
            || failedCount < 0
            || (long) completedCount + failedCount > targetCount) {
            throw new IllegalArgumentException(
                "evaluator rerun counts are inconsistent"
            );
        }
    }
}
