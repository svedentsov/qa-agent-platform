package com.svedentsov.qa.orchestration.runtime.source.ingestion;

public enum SourceBackfillStatus {
    RUNNING,
    COMPLETED,
    COMPLETED_WITH_QUARANTINE,
    FAILED,
    CANCELLED;

    public boolean terminal() {
        return this != RUNNING;
    }
}
