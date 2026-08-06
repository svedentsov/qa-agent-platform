package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .LlmExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Read-only projection over immutable run/profile/evaluator lineage. */
public interface PushEvaluatorExecutionHistoryPort {

    Flux<ExecutionSummary> list(ExecutionQuery query);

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

    record ExecutionQuery(
            UUID projectId,
            String evaluatorCode,
            Integer evaluatorVersion,
            String status,
            UUID profileId,
            UUID runId,
            Instant from,
            Instant to,
            Instant cursorStartedAt,
            UUID cursorRunId,
            int limit
    ) {
    }
}
