package com.svedentsov.qa.orchestration.runtime.source;

public enum SourceLifecycleStatus {
    UPLOADED,
    EXTRACTING,
    INDEXING,
    READY,
    FAILED,
    QUARANTINED,
    DELETED
}
