package com.svedentsov.qa.orchestration.durability.metrics;

/** Storage-neutral queue states exposed by aggregated snapshots. */
public enum DurableQueueState {
    READY("ready"),
    CLAIMED("claimed"),
    RETRY_WAIT("retry_wait"),
    COMPLETED("completed"),
    ISOLATED("isolated"),
    OPERATOR_ACTION("operator_action");

    private final String tag;

    DurableQueueState(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
