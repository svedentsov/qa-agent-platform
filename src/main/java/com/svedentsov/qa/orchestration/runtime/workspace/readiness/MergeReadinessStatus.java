package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

/** Итог ручной готовности к слиянию. Автоматическое слияние этим статусом не включается. */
public enum MergeReadinessStatus {
    READY,
    BLOCKED,
    UNKNOWN;

    public boolean readyForManualMerge() {
        return this == READY;
    }
}
