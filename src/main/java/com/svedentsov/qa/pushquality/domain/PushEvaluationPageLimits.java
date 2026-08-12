package com.svedentsov.qa.pushquality.domain;

/**
 * Canonical pagination policy shared by domain pages, HTTP adapters and the
 * versioned Push Quality OpenAPI contract.
 */
public final class PushEvaluationPageLimits {

    public static final int HISTORY_DEFAULT_PAGE_SIZE = 20;
    public static final int HISTORY_MAX_PAGE_SIZE = 200;
    public static final int ROWS_DEFAULT_PAGE_SIZE = 20;
    public static final int ROWS_MAX_PAGE_SIZE = 200;

    public static final String HISTORY_DEFAULT_PAGE_SIZE_TEXT = "20";
    public static final String ROWS_DEFAULT_PAGE_SIZE_TEXT = "20";

    private PushEvaluationPageLimits() {
    }
}
