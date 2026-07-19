package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueState;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import io.r2dbc.spi.Row;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Objects;

/** Package-owned mapping boundary from one aggregate row to low-cardinality queue facts. */
final class TaskBoardQueueProbeRowMapper {

    DurableQueueInspection map(Row row, Instant observedAt) {
        Row aggregate = Objects.requireNonNull(row, "row");
        Instant observed = Objects.requireNonNull(observedAt, "observedAt");
        EnumMap<DurableQueueState, DurableQueueSnapshot.StateSnapshot> states =
                new EnumMap<>(DurableQueueState.class);
        states.put(DurableQueueState.READY, state(aggregate, "ready", observed));
        states.put(DurableQueueState.CLAIMED, state(aggregate, "claimed", observed));
        states.put(DurableQueueState.COMPLETED, state(aggregate, "completed", observed));
        states.put(DurableQueueState.ISOLATED, state(aggregate, "isolated", observed));
        states.put(DurableQueueState.OPERATOR_ACTION, state(aggregate, "operator_action", observed));

        long expiredLeases = count(aggregate, "expired_leases");
        long orphanLeases = count(aggregate, "orphan_leases");
        long coordinateMismatches = count(aggregate, "coordinate_mismatches");
        EnumSet<DurableQueueReconciliationResult> findings =
                EnumSet.noneOf(DurableQueueReconciliationResult.class);
        if (expiredLeases > 0) {
            findings.add(DurableQueueReconciliationResult.EXPIRED_LEASE);
        }
        if (orphanLeases > 0) {
            findings.add(DurableQueueReconciliationResult.ORPHAN_LEASE);
        }
        if (coordinateMismatches > 0) {
            findings.add(DurableQueueReconciliationResult.COORDINATE_MISMATCH);
        }
        if (states.get(DurableQueueState.ISOLATED).depth() > 0) {
            findings.add(DurableQueueReconciliationResult.MANUAL_REQUIRED);
        }
        if (states.get(DurableQueueState.OPERATOR_ACTION).depth() > 0) {
            findings.add(DurableQueueReconciliationResult.MANUAL_REQUIRED);
        }
        return new DurableQueueInspection(
                new DurableQueueSnapshot(DurableQueueName.TASKBOARD, states, expiredLeases),
                findings);
    }

    private DurableQueueSnapshot.StateSnapshot state(
            Row row,
            String prefix,
            Instant observedAt
    ) {
        long depth = count(row, prefix + "_depth");
        if (depth == 0) {
            return DurableQueueSnapshot.StateSnapshot.empty();
        }
        OffsetDateTime oldest = row.get(prefix + "_oldest_at", OffsetDateTime.class);
        if (oldest == null) {
            throw new IllegalStateException(prefix + " oldest timestamp is missing for a non-empty state");
        }
        Instant oldestInstant = oldest.toInstant();
        Duration age = oldestInstant.isAfter(observedAt)
                ? Duration.ZERO
                : Duration.between(oldestInstant, observedAt);
        return new DurableQueueSnapshot.StateSnapshot(depth, age);
    }

    private long count(Row row, String column) {
        Long value = row.get(column, Long.class);
        if (value == null || value < 0) {
            throw new IllegalStateException(column + " must contain a non-negative aggregate count");
        }
        return value;
    }
}
