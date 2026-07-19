package com.svedentsov.qa.orchestration.durability.metrics;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Aggregated queue state; it deliberately contains no work-item identifiers. */
public record DurableQueueSnapshot(
        DurableQueueName queue,
        Map<DurableQueueState, StateSnapshot> states,
        long expiredLeases
) {

    public DurableQueueSnapshot {
        queue = Objects.requireNonNull(queue, "queue");
        if (expiredLeases < 0) {
            throw new IllegalArgumentException("expiredLeases must not be negative");
        }
        EnumMap<DurableQueueState, StateSnapshot> normalized =
                new EnumMap<>(DurableQueueState.class);
        if (states != null) {
            states.forEach((state, snapshot) -> normalized.put(
                    Objects.requireNonNull(state, "state"),
                    Objects.requireNonNull(snapshot, "stateSnapshot")));
        }
        for (DurableQueueState state : DurableQueueState.values()) {
            normalized.putIfAbsent(state, StateSnapshot.empty());
        }
        states = Map.copyOf(normalized);
    }

    public StateSnapshot state(DurableQueueState state) {
        return states.get(Objects.requireNonNull(state, "state"));
    }

    public record StateSnapshot(long depth, Duration oldestAge) {

        public StateSnapshot {
            oldestAge = Objects.requireNonNull(oldestAge, "oldestAge");
            if (depth < 0 || oldestAge.isNegative()) {
                throw new IllegalArgumentException("depth and oldestAge must not be negative");
            }
            if (depth == 0 && !oldestAge.isZero()) {
                throw new IllegalArgumentException("an empty state cannot have a positive oldestAge");
            }
        }

        public static StateSnapshot empty() {
            return new StateSnapshot(0, Duration.ZERO);
        }
    }
}
