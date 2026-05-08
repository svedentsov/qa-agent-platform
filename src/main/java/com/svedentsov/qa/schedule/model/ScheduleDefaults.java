package com.svedentsov.qa.schedule.model;

public final class ScheduleDefaults {

    public static final long DEFAULT_TIMEOUT_MS = 300_000L;
    public static final long DEFAULT_MAX_RETRIES = 3L;
    public static final long DEFAULT_RETRY_INITIAL_DELAY_MS = 30_000L;
    public static final double DEFAULT_RETRY_MULTIPLIER = 2.0D;
    public static final long DEFAULT_RETRY_MAX_DELAY_MS = 900_000L;
    public static final int DEFAULT_PREVIEW_COUNT = 5;
    public static final int MAX_PREVIEW_COUNT = 50;

    private ScheduleDefaults() {
    }
}
