package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorTaskOutput;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Publishes validated per-check results while the containing row is still
 * being evaluated.
 *
 * <p>The canonical row result remains the source of truth after completion.
 * This projection only closes the read-model gap between a validated check
 * result and the final row commit.</p>
 */
public interface PushEvaluatorProgressProjectionPort {

    Mono<Void> project(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId,
        ConfigurableEvaluatorTaskOutput output
    );

    static PushEvaluatorProgressProjectionPort noOp() {
        return (projectId, runId, rowEvaluationId, output) -> {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(output, "output");
            return Mono.empty();
        };
    }
}
