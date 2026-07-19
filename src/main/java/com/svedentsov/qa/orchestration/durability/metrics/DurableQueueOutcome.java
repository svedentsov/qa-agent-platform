package com.svedentsov.qa.orchestration.durability.metrics;

/** Fixed queue outcomes allowed in low-cardinality metrics. */
public enum DurableQueueOutcome {
    SUCCEEDED("succeeded"),
    EMPTY("empty"),
    CONFLICT("conflict"),
    FAILED("failed"),
    CANCELLED("cancelled");

    private final String tag;

    DurableQueueOutcome(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
