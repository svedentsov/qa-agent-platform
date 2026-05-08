package com.svedentsov.qa.schedule.model;

public enum RetryState {
    NONE,
    QUEUED,
    RUNNING_RETRY,
    EXHAUSTED
}
