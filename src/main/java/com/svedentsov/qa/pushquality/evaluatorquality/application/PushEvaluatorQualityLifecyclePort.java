package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Transactional cancel/retry boundary for a durable comparison ledger. */
public interface PushEvaluatorQualityLifecyclePort {

    enum CommandType {
        COMPARISON_CANCEL,
        COMPARISON_RETRY
    }

    record LifecycleCommand(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String actorId,
        CommandType type,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record LifecycleResult(
        UUID comparisonId,
        ComparisonStatus status,
        long aggregateRevision,
        int completedSlotsReused,
        int slotsChanged,
        boolean idempotentReplay
    ) {
        public LifecycleResult replayed() {
            return new LifecycleResult(
                comparisonId, status, aggregateRevision,
                completedSlotsReused, slotsChanged, true
            );
        }
    }

    Mono<Boolean> exists(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    );

    /** Empty means a lifecycle conflict or an idempotency-key mismatch. */
    Mono<LifecycleResult> execute(LifecycleCommand command);
}
