package com.svedentsov.qa.orchestration.durability.metrics;

import java.util.Objects;

/** Bounded isolation reasons tied to exactly one durable queue. */
public enum DurableQueueIsolationReason {
    CONVERSATION_UNKNOWN(DurableQueueName.CONVERSATION_PROJECTION, "UNKNOWN"),
    PROJECTION_CONSUMER_FAILED(DurableQueueName.CONVERSATION_PROJECTION, "PROJECTION_CONSUMER_FAILED"),
    PROJECTION_LEASE_EXHAUSTED(DurableQueueName.CONVERSATION_PROJECTION, "LEASE_EXHAUSTED"),
    PROJECTION_COORDINATE_MISMATCH(DurableQueueName.CONVERSATION_PROJECTION, "COORDINATE_MISMATCH"),

    SOURCE_UNKNOWN(DurableQueueName.SOURCE_INGESTION, "UNKNOWN"),
    EXTRACTION_FAILED(DurableQueueName.SOURCE_INGESTION, "EXTRACTION_FAILED"),
    INDEXING_FAILED(DurableQueueName.SOURCE_INGESTION, "INDEXING_FAILED"),
    SOURCE_INTEGRITY_FAILURE(DurableQueueName.SOURCE_INGESTION, "INTEGRITY_FAILURE"),

    TASKBOARD_UNKNOWN(DurableQueueName.TASKBOARD, "UNKNOWN"),
    TASK_FAILURE_LIMIT(DurableQueueName.TASKBOARD, "FAILURE_LIMIT"),
    TASK_STALE_FENCE(DurableQueueName.TASKBOARD, "STALE_FENCE"),
    TASK_STATE_MISMATCH(DurableQueueName.TASKBOARD, "STATE_MISMATCH"),

    TRANSCRIPT_UNKNOWN(DurableQueueName.TRANSCRIPT_RECOVERY, "UNKNOWN"),
    TRANSCRIPT_TOOLSET_CHANGED(DurableQueueName.TRANSCRIPT_RECOVERY, "TOOLSET_CHANGED"),
    TRANSCRIPT_INVALID(DurableQueueName.TRANSCRIPT_RECOVERY, "TRANSCRIPT_INVALID"),
    TRANSCRIPT_AMBIGUOUS_SIDE_EFFECT(DurableQueueName.TRANSCRIPT_RECOVERY, "AMBIGUOUS_SIDE_EFFECT");

    private final DurableQueueName queue;
    private final String tag;

    DurableQueueIsolationReason(DurableQueueName queue, String tag) {
        this.queue = queue;
        this.tag = tag;
    }

    public DurableQueueName queue() {
        return queue;
    }

    public String tag() {
        return tag;
    }

    public boolean supports(DurableQueueName requestedQueue) {
        return queue == requestedQueue;
    }

    public static DurableQueueIsolationReason unknown(DurableQueueName queue) {
        return switch (Objects.requireNonNull(queue, "queue")) {
            case CONVERSATION_PROJECTION -> CONVERSATION_UNKNOWN;
            case SOURCE_INGESTION -> SOURCE_UNKNOWN;
            case TASKBOARD -> TASKBOARD_UNKNOWN;
            case TRANSCRIPT_RECOVERY -> TRANSCRIPT_UNKNOWN;
        };
    }
}
