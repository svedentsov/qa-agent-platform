package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsSort;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Bulk, project-partitioned persistence boundary for the investigation read
 * model. The main operation expands evaluator results once in PostgreSQL;
 * callers never fan out one request per run or matrix cell.
 */
public interface PushQualityInvestigationQueryPort {

    Mono<InvestigationFacts> investigate(
        UUID projectId,
        Instant from,
        Instant to,
        Set<String> runTypes,
        int limit
    );

    Mono<AffectedRowsFacts> findAffectedRows(
        UUID projectId,
        UUID runId,
        List<String> evaluatorCodes,
        BigDecimal attentionScoreExclusive,
        AffectedRowsSort sort,
        int page,
        int size
    );

    record InvestigationFacts(
        Instant dataWatermark,
        List<RunFacts> runs
    ) {

        public InvestigationFacts {
            runs = List.copyOf(runs == null ? List.of() : runs);
        }
    }

    record RunFacts(
        UUID runId,
        String sourceFilename,
        String sourceState,
        String runType,
        String status,
        int totalRows,
        int processedRows,
        BigDecimal totalScore,
        String systemBatchVerdict,
        String effectiveBatchVerdict,
        String configFingerprint,
        String populationFingerprint,
        UUID profileId,
        Integer profileVersion,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        Instant dataWatermark,
        List<EvaluatorFacts> evaluators
    ) {

        public RunFacts {
            evaluators = List.copyOf(
                evaluators == null ? List.of() : evaluators
            );
        }
    }

    record EvaluatorFacts(
        int ordinal,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        String familyCode,
        String scoreGroupId,
        UUID evaluatorVersionId,
        Integer evaluatorVersion,
        int expectedRows,
        int observedRows,
        int scoredRows,
        int notApplicableRows,
        int failedRows,
        int missingRows,
        int affectedRows,
        BigDecimal coveragePercent,
        BigDecimal averageScore,
        String status
    ) {
    }

    record AffectedRowsFacts(
        long totalItems,
        List<AffectedRowFacts> items
    ) {

        public AffectedRowsFacts {
            items = List.copyOf(items == null ? List.of() : items);
        }
    }

    record AffectedRowFacts(
        UUID rowId,
        int rowNumber,
        UUID rowEvaluationId,
        String systemVerdict,
        String effectiveVerdict,
        String sourceState,
        String contentVisibility,
        List<AffectedResultFacts> results
    ) {

        public AffectedRowFacts {
            results = List.copyOf(results == null ? List.of() : results);
        }
    }

    record AffectedResultFacts(
        String evaluatorCode,
        String status,
        BigDecimal score,
        String reasonSummary,
        boolean hasEvidence
    ) {
    }
}
