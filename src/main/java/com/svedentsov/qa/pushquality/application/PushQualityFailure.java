package com.svedentsov.qa.pushquality.application;

import java.util.Objects;

/**
 * Typed application failure whose transport representation is selected by
 * the API adapter.
 */
public final class PushQualityFailure extends RuntimeException {

    private final FailureKind kind;

    public PushQualityFailure(FailureKind kind, String reason) {
        this(kind, reason, null);
    }

    public PushQualityFailure(
            FailureKind kind,
            String reason,
            Throwable cause
    ) {
        super(requireReason(reason), cause);
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    public FailureKind kind() {
        return kind;
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(
                    "Push Quality failure reason is required"
            );
        }
        return reason;
    }

    public enum FailureKind {
        BAD_REQUEST,
        UNAUTHORIZED,
        NOT_FOUND,
        CONFLICT,
        GONE,
        PRECONDITION_REQUIRED,
        PRECONDITION_FAILED,
        TOO_MANY_REQUESTS,
        UNPROCESSABLE_ENTITY,
        SERVICE_UNAVAILABLE
    }
}
