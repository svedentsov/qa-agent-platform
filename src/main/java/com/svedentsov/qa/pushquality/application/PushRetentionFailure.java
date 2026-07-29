package com.svedentsov.qa.pushquality.application;

/**
 * Privacy-safe failure raised by the Push Quality retention workflow.
 */
public final class PushRetentionFailure extends RuntimeException {

    private final String failureCode;

    public PushRetentionFailure(String failureCode, String message) {
        super(message);
        if (failureCode == null
                || !failureCode.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(
                    "failureCode must be a bounded uppercase code"
            );
        }
        this.failureCode = failureCode;
    }

    public String failureCode() {
        return failureCode;
    }
}
