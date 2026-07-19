package com.svedentsov.qa.orchestration.durability.metrics;

/** Fixed reconciliation results; record identifiers never become metric tags. */
public enum DurableQueueReconciliationResult {
    CONSISTENT("consistent"),
    STALE_READY("stale_ready"),
    EXPIRED_LEASE("expired_lease"),
    MISSING_RECEIPT("missing_receipt"),
    ORPHAN_LEASE("orphan_lease"),
    COORDINATE_MISMATCH("coordinate_mismatch"),
    SEQUENCE_MISMATCH("sequence_mismatch"),
    MANUAL_REQUIRED("manual_required");

    private final String tag;

    DurableQueueReconciliationResult(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
