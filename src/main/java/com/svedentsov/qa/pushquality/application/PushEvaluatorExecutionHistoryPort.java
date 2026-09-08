package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.LlmExchange;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-only projection over immutable run/profile/evaluator lineage.
 */
public interface PushEvaluatorExecutionHistoryPort {

    Flux<ExecutionSummary> list(ExecutionQuery query);

    /**
     * Bounded fleet projection used by the evaluator matrix. Implementations
     * must load all evaluator/run cells in one query, never one query per row.
     */
    Flux<ExecutionSummary> listFleet(FleetExecutionQuery query);

    Mono<ExecutionSummary> find(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    );

    Flux<ExecutionRow> findRows(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    );

    Flux<LlmExchange> findLlmExchanges(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    );

    Flux<ExecutionAttemptLineage> findAttemptLineage(
        UUID projectId,
        UUID runId,
        UUID evaluatorVersionId
    );

    /** Lazy immutable value read; the requested evaluator must belong to the exact shared attempt. */
    Mono<ExecutionAttemptResult> findAttemptResult(UUID projectId, String evaluatorCode, UUID runId,
        UUID evaluatorVersionId, UUID attemptId, String itemRef);

    record ExecutionQuery(
        UUID projectId,
        String evaluatorCode,
        Integer evaluatorVersion,
        String status,
        String runScope,
        UUID profileId,
        UUID runId,
        Instant from,
        Instant to,
        Instant cursorStartedAt,
        UUID cursorRunId,
        int limit,
        UUID evaluatorVersionId
    ) {
        public ExecutionQuery(UUID projectId, String evaluatorCode, Integer evaluatorVersion, String status,
            String runScope, UUID profileId, UUID runId, Instant from, Instant to, Instant cursorStartedAt,
            UUID cursorRunId, int limit) {
            this(projectId, evaluatorCode, evaluatorVersion, status, runScope, profileId, runId, from, to,
                cursorStartedAt, cursorRunId, limit, null);
        }
    }

    record FleetExecutionQuery(
        UUID projectId,
        Instant from,
        Instant asOf,
        String runScope,
        int columnLimit,
        int resultLimit
    ) {
        public FleetExecutionQuery {
            if (projectId == null || from == null || asOf == null
                || !from.isBefore(asOf)) {
                throw new IllegalArgumentException(
                    "Fleet execution window is invalid"
                );
            }
            if (columnLimit < 1 || columnLimit > 32
                || resultLimit < columnLimit || resultLimit > 50_000) {
                throw new IllegalArgumentException(
                    "Fleet execution bounds are invalid"
                );
            }
        }
    }
}
