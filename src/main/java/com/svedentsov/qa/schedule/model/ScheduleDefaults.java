package com.svedentsov.qa.schedule.model;

public final class ScheduleDefaults {

    public static final long DEFAULT_TIMEOUT_MS = 300_000L;
    public static final long DEFAULT_MAX_RETRIES = 3L;
    public static final int DEFAULT_PREVIEW_COUNT = 5;
    public static final int MAX_PREVIEW_COUNT = 50;

    private ScheduleDefaults() {
    }
}
