package com.svedentsov.qa.orchestration.runtime.grounding;

public enum FreshnessStatus {
    CURRENT,
    PINNED_SNAPSHOT,
    STALE,
    EXPIRED,
    UNKNOWN,
    NOT_ASSESSED
}
