package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueState;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;

final class SourceIngestionQueueProbeMapper {

    private static final Duration STALE_READY_THRESHOLD = Duration.ofMinutes(3);

    private SourceIngestionQueueProbeMapper() {
    }

    static DurableQueueInspection map(Aggregate aggregate, Instant observedAt) {
        Aggregate source = Objects.requireNonNull(aggregate, "aggregate");
        Instant observation = Objects.requireNonNull(observedAt, "observedAt");
        EnumMap<DurableQueueState, DurableQueueSnapshot.StateSnapshot> states =
                new EnumMap<>(DurableQueueState.class);
        states.put(DurableQueueState.READY,
                state(source.readyDepth(), source.readyOldestAt(), observation));
        states.put(DurableQueueState.RETRY_WAIT,
                state(source.retryWaitDepth(), source.retryWaitOldestAt(), observation));
        states.put(DurableQueueState.CLAIMED,
                state(source.claimedDepth(), source.claimedOldestAt(), observation));
        states.put(DurableQueueState.COMPLETED,
                state(source.completedDepth(), source.completedOldestAt(), observation));
        states.put(DurableQueueState.ISOLATED,
                state(source.isolatedDepth(), source.isolatedOldestAt(), observation));
        states.put(DurableQueueState.OPERATOR_ACTION, DurableQueueSnapshot.StateSnapshot.empty());

        DurableQueueSnapshot snapshot = new DurableQueueSnapshot(
                DurableQueueName.SOURCE_INGESTION,
                Map.copyOf(states),
                source.expiredLeases()
        );
        EnumSet<DurableQueueReconciliationResult> findings =
                EnumSet.noneOf(DurableQueueReconciliationResult.class);
        if (source.expiredLeases() > 0) {
            findings.add(DurableQueueReconciliationResult.EXPIRED_LEASE);
        }
        if (snapshot.state(DurableQueueState.READY).oldestAge()
                .compareTo(STALE_READY_THRESHOLD) > 0) {
            findings.add(DurableQueueReconciliationResult.STALE_READY);
        }
        if (source.missingReceipts() > 0) {
            findings.add(DurableQueueReconciliationResult.MISSING_RECEIPT);
        }
        if (source.isolatedDepth() > 0) {
            findings.add(DurableQueueReconciliationResult.MANUAL_REQUIRED);
        }
        return new DurableQueueInspection(snapshot, findings);
    }

    private static DurableQueueSnapshot.StateSnapshot state(
            long depth,
            Instant oldestAt,
            Instant observedAt
    ) {
        if (depth == 0) {
            return DurableQueueSnapshot.StateSnapshot.empty();
        }
        if (oldestAt == null || oldestAt.isAfter(observedAt)) {
            return new DurableQueueSnapshot.StateSnapshot(depth, Duration.ZERO);
        }
        return new DurableQueueSnapshot.StateSnapshot(depth, Duration.between(oldestAt, observedAt));
    }

    record Aggregate(
            long readyDepth,
            Instant readyOldestAt,
            long retryWaitDepth,
            Instant retryWaitOldestAt,
            long claimedDepth,
            Instant claimedOldestAt,
            long completedDepth,
            Instant completedOldestAt,
            long isolatedDepth,
            Instant isolatedOldestAt,
            long expiredLeases,
            long missingReceipts
    ) {
    }
}
