package com.svedentsov.qa.orchestration.durability.metrics;

/** Fixed queue operations allowed in low-cardinality metrics. */
public enum DurableQueueOperation {
    ENQUEUE("enqueue"),
    CLAIM("claim"),
    HEARTBEAT("heartbeat"),
    COMPLETE("complete"),
    RETRY("retry"),
    RECLAIM("reclaim"),
    RECONCILE("reconcile"),
    ISOLATE("isolate"),
    RETENTION("retention");

    private final String tag;

    DurableQueueOperation(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
