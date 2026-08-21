package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Project-scoped read port for Push Quality status and row-list resources.
 */
public interface PushEvaluationQueryPort {

    int MAX_PAGE_SIZE = PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    Mono<StatusProjection> findStatus(UUID projectId, UUID runId);

    Mono<RunHistoryPage> findHistory(
        UUID projectId,
        int page,
        int size
    );

    default Mono<RunHistoryPage> findHistory(
        UUID projectId,
        int page,
        int size,
        String auditApiVersion
    ) {
        return findHistory(projectId, page, size);
    }

    Mono<RowsPage> findRows(UUID projectId, UUID runId, int page, int size);

    Mono<EvaluatorSummary> findEvaluatorSummary(UUID projectId, UUID runId);

    default Mono<EvaluatorRowsPage> findEvaluatorRows(
        UUID projectId,
        UUID runId,
        String evaluatorCode,
        int page,
        int size
    ) {
        return Mono.empty();
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        boolean descending,
        int page,
        int size
    ) {
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCode,
            status,
            null,
            null,
            AllEvaluatorRowsSortField.ROW_NUMBER,
            descending,
            List.of(),
            page,
            size
        );
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        AllEvaluatorRowsSortField sortField,
        boolean descending,
        List<UUID> sourceRowOrder,
        int page,
        int size
    ) {
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCode,
            status,
            null,
            null,
            sortField,
            descending,
            sourceRowOrder,
            page,
            size
        );
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        AllEvaluatorRowsSortField sortField,
        boolean descending,
        List<UUID> sourceRowOrder,
        int page,
        int size
    ) {
        return Mono.empty();
    }

    default Mono<TriageMatrixPage> findTriageMatrix(
        UUID projectId,
        UUID runId,
        List<String> evaluatorCodes,
        int page,
        int size
    ) {
        return Mono.empty();
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        AllEvaluatorRowsSortOrder primary = sortOrders == null
            || sortOrders.isEmpty()
            ? new AllEvaluatorRowsSortOrder(
                AllEvaluatorRowsSortField.ROW_NUMBER,
                false
            )
            : sortOrders.getFirst();
        List<UUID> sourceRowOrder = sourceSortRanks == null
            ? List.of()
            : sourceSortRanks.getOrDefault(primary.field(), Map.of())
                .entrySet()
                .stream()
                .sorted(Comparator
                    .<Map.Entry<UUID, Long>, Long>comparing(
                        Map.Entry::getValue
                    )
                    .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .toList();
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCode,
            status,
            minimumScore,
            maximumScore,
            primary.field(),
            primary.descending(),
            sourceRowOrder,
            page,
            size
        );
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        List<String> evaluatorCodes,
        List<String> excludedEvaluatorCodes,
        List<EvaluatorRowStatus> statuses,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        if (excludedEvaluatorCodes != null
            && !excludedEvaluatorCodes.isEmpty()) {
            return Mono.empty();
        }
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCodes,
            statuses,
            minimumScore,
            maximumScore,
            sortOrders,
            sourceSortRanks,
            page,
            size
        );
    }

    default Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        List<String> evaluatorCodes,
        List<EvaluatorRowStatus> statuses,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        if ((evaluatorCodes != null && evaluatorCodes.size() > 1)
            || (statuses != null && statuses.size() > 1)) {
            return Mono.empty();
        }
        String evaluatorCode = evaluatorCodes == null
            || evaluatorCodes.isEmpty()
            ? null
            : evaluatorCodes.getFirst();
        EvaluatorRowStatus status = statuses == null || statuses.isEmpty()
            ? null
            : statuses.getFirst();
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCode,
            status,
            minimumScore,
            maximumScore,
            sortOrders,
            sourceSortRanks,
            page,
            size
        );
    }
}
