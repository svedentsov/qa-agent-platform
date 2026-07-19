package com.svedentsov.qa.assistant.contract;

public enum AssistantSourceFailureCode {
    SOURCE_NOT_BOUND(false, false, "No source is bound to this conversation branch."),
    SOURCE_NOT_READY(true, false, "The selected source is not ready yet."),
    SOURCE_NOT_FOUND(false, false, "The selected source is unavailable."),
    SOURCE_FORBIDDEN(false, true, "The selected source is unavailable."),
    SOURCE_AMBIGUOUS(false, false, "Several sources match this request; select one explicitly."),
    SOURCE_GONE(false, false, "The selected source has been deleted."),
    EXTRACTION_FAILED(true, false, "The source could not be extracted."),
    INDEXING_FAILED(true, false, "The source could not be indexed."),
    NO_RELEVANT_CHUNK(false, false, "No relevant content was found in the selected source."),
    STALE_SOURCE_VERSION(true, false, "The selected source version is stale."),
    PAYLOAD_TOO_LARGE(false, false, "The source exceeds the allowed size.");

    private final boolean retryable;
    private final boolean auditOnly;
    private final String publicMessage;

    AssistantSourceFailureCode(boolean retryable, boolean auditOnly, String publicMessage) {
        this.retryable = retryable;
        this.auditOnly = auditOnly;
        this.publicMessage = publicMessage;
    }

    public AssistantSourceFailureCode publicCode() {
        return auditOnly ? SOURCE_NOT_FOUND : this;
    }

    public boolean retryable() {
        return retryable;
    }

    public boolean auditOnly() {
        return auditOnly;
    }

    public String publicMessage() {
        return publicCode() == this ? publicMessage : publicCode().publicMessage;
    }
}
