package com.svedentsov.qa.assistant.contract;

public enum AssistantErrorCode {
    VALIDATION("validation", false), AUTHORIZATION("authorization", false), POLICY_DENIED("policy", false),
    DEPENDENCY_UNAVAILABLE("dependency", true), TIMEOUT("timeout", true), CONFLICT("conflict", true),
    INTEGRITY_FAILURE("integrity", false), PAYLOAD_TOO_LARGE("validation", false),
    PROVIDER_FAILURE("provider", true), INTERNAL_FAILURE("internal", false);

    private final String category;
    private final boolean retryable;

    AssistantErrorCode(String category, boolean retryable) {
        this.category = category;
        this.retryable = retryable;
    }

    public String category() {
        return category;
    }

    public boolean retryable() {
        return retryable;
    }
}
