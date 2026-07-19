package com.svedentsov.qa.assistant.contract;

public record AssistantError(AssistantErrorCode code, String safeMessage, String diagnosticReference) {
    public AssistantError {
        if (code == null) {
            throw new IllegalArgumentException("code is required");
        }
        safeMessage = safeMessage == null || safeMessage.isBlank() ? "Assistant operation failed." : safeMessage.trim();
        diagnosticReference = diagnosticReference == null ? "" : diagnosticReference.trim();
    }

    public boolean retryable() {
        return code.retryable();
    }
}
