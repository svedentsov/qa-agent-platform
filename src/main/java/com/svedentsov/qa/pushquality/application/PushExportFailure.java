package com.svedentsov.qa.pushquality.application;

public final class PushExportFailure extends RuntimeException {

    private final String failureCode;
    private final boolean retryable;

    public PushExportFailure(
            String failureCode,
            boolean retryable,
            String message
    ) {
        super(message);
        if (failureCode == null
                || !failureCode.matches("[A-Z][A-Z0-9_]{2,79}")) {
            throw new IllegalArgumentException(
                    "Export failure code must be a bounded machine code"
            );
        }
        this.failureCode = failureCode;
        this.retryable = retryable;
    }

    public String failureCode() {
        return failureCode;
    }

    public boolean retryable() {
        return retryable;
    }
}
