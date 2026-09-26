package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Project-scoped evaluator result and triage reads for completed runs. */
public interface PushEvaluatorResultsReadPort {

    int MAX_PAGE_SIZE = PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    Mono<EvaluatorSummary> findEvaluatorSummary(UUID projectId, UUID runId);

    Mono<EvaluatorRowsPage> findEvaluatorRows(
        UUID projectId,
        UUID runId,
        String evaluatorCode,
        int page,
        int size
    );

    Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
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
    );

    Mono<TriageMatrixPage> findTriageMatrix(
        UUID projectId,
        UUID runId,
        List<String> evaluatorCodes,
        int page,
        int size
    );
}
