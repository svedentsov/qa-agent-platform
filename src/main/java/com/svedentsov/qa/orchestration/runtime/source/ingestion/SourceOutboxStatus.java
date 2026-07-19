package com.svedentsov.qa.orchestration.runtime.source.ingestion;

public enum SourceOutboxStatus {
    PENDING,
    CLAIMED,
    RETRY_WAIT,
    COMPLETED,
    DEAD_LETTER
}
