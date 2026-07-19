package com.svedentsov.qa.orchestration.durability.metrics;

/** Fixed queue names allowed in low-cardinality metrics. */
public enum DurableQueueName {
    CONVERSATION_PROJECTION("conversation_projection"),
    SOURCE_INGESTION("source_ingestion"),
    TASKBOARD("taskboard"),
    TRANSCRIPT_RECOVERY("transcript_recovery");

    private final String tag;

    DurableQueueName(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
