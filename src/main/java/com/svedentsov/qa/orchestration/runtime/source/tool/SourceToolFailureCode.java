package com.svedentsov.qa.orchestration.runtime.source.tool;

/** Public, typed failures produced before or around Source Registry resolution. */
public enum SourceToolFailureCode {
    INVALID_ARGUMENTS(true, false),
    CORRELATION_REQUIRED(false, false),
    RETRIEVAL_UNAVAILABLE(true, true),
    EVIDENCE_COMMIT_FAILED(false, true);

    private final boolean repairable;
    private final boolean retryable;

    SourceToolFailureCode(boolean repairable, boolean retryable) {
        this.repairable = repairable;
        this.retryable = retryable;
    }

    public boolean repairable() {
        return repairable;
    }

    public boolean retryable() {
        return retryable;
    }
}
