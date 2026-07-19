package com.svedentsov.qa.assistant.contract;

public enum AssistantSourceLifecycleStatus {
    UPLOADED,
    EXTRACTING,
    INDEXING,
    READY,
    FAILED,
    QUARANTINED,
    DELETED
}
