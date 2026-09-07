package com.svedentsov.qa.pushquality.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Bounded-cardinality operational signals for fenced worker queues.
 */
public interface PushWorkerLeaseMetricsPort {

    void observeQueue(
        WorkerKind worker,
        QueueSnapshot snapshot
    );

    void recordLeaseEvent(
        WorkerKind worker,
        LeaseEvent event
    );

    enum WorkerKind {
        EVALUATION,
        ROW,
        EXPORT,
        DATASET_EXPORT,
        DATASET_EXPORT_RETENTION,
        RETENTION,
        PUBLICATION,
        EVALUATOR_TEST,
        EVALUATOR_RERUN
    }

    enum LeaseEvent {
        RENEWED,
        LOST,
        RENEW_ERROR,
        CLEANUP_TIMEOUT,
        CANCELLED,
        RETRY_EXHAUSTED
    }

    record QueueSnapshot(
        long depth,
        Duration oldestReadyAge,
        Instant observedAt
    ) {

        public QueueSnapshot {
            if (depth < 0) {
                throw new IllegalArgumentException(
                    "queue depth cannot be negative"
                );
            }
            Objects.requireNonNull(oldestReadyAge, "oldestReadyAge");
            if (oldestReadyAge.isNegative()) {
                throw new IllegalArgumentException(
                    "oldest queue age cannot be negative"
                );
            }
            Objects.requireNonNull(observedAt, "observedAt");
        }
    }
}
