package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** One read-only inspection result, without record-level identifiers or payloads. */
public record DurableQueueInspection(
        DurableQueueSnapshot snapshot,
        Set<DurableQueueReconciliationResult> reconciliationResults
) {

    public DurableQueueInspection {
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
        EnumSet<DurableQueueReconciliationResult> normalized =
                EnumSet.noneOf(DurableQueueReconciliationResult.class);
        if (reconciliationResults != null) {
            normalized.addAll(reconciliationResults);
        }
        if (normalized.isEmpty()) {
            normalized.add(DurableQueueReconciliationResult.CONSISTENT);
        }
        if (normalized.size() > 1
                && normalized.contains(DurableQueueReconciliationResult.CONSISTENT)) {
            throw new IllegalArgumentException(
                    "CONSISTENT cannot be combined with reconciliation findings");
        }
        reconciliationResults = Set.copyOf(normalized);
    }
}
