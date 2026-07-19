package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;

/**
 * Public, typed source failure. Audit-only codes are made opaque at construction time and no
 * internal exception message or storage locator is accepted by this DTO.
 */
public record SourceFailure(
        SourceFailureCode code,
        String message,
        boolean retryable
) {

    public SourceFailure {
        code = Objects.requireNonNull(code, "code").publicCode();
        message = code.publicMessage();
        retryable = code.retryable();
    }

    public static SourceFailure fromInternal(SourceFailureCode internalCode) {
        return new SourceFailure(internalCode, null, false);
    }
}
