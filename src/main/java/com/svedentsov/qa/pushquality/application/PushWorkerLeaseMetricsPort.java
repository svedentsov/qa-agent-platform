package com.svedentsov.qa.pushquality.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Bounded-cardinality operational signals for fenced worker queues. */
public interface PushWorkerLeaseMetricsPort {

    default void observeQueue(
            WorkerKind worker,
            QueueSnapshot snapshot
    ) { }

    default void recordLeaseEvent(
            WorkerKind worker,
            LeaseEvent event
    ) { }

    static PushWorkerLeaseMetricsPort noop() {
        return new PushWorkerLeaseMetricsPort() { };
    }

    enum WorkerKind {
        EVALUATION,
        ROW,
        EXPORT,
        RETENTION,
        PUBLICATION,
        PROFILE_CALIBRATION
    }

    enum LeaseEvent {
        RENEWED,
        LOST,
        RENEW_ERROR,
        CLEANUP_TIMEOUT,
        CANCELLED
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
