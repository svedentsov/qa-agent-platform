package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.shared.exception.StablePublicErrorCode;

import java.util.Objects;

/**
 * Typed application failure whose transport representation is selected by
 * the API adapter.
 */
public final class PushQualityFailure extends RuntimeException
    implements StablePublicErrorCode {

    private static final String GENERIC_CODE = "PUSH_QUALITY_REQUEST_FAILED";

    private final FailureKind kind;
    private final String code;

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
        this.code = stableCode(reason);
    }

    public FailureKind kind() {
        return kind;
    }

    /**
     * Stable, bounded transport code. The human-readable reason may contain
     * diagnostic context, but RFC 7807 clients must never have to parse it.
     */
    public String code() {
        return code;
    }

    @Override
    public String stablePublicErrorCode() {
        return code;
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(
                "Push Quality failure reason is required"
            );
        }
        return reason;
    }

    private static String stableCode(String reason) {
        String value = requireReason(reason).trim();
        int end = 0;
        while (end < value.length() && end < 120) {
            char character = value.charAt(end);
            if ((character >= 'A' && character <= 'Z')
                || (character >= '0' && character <= '9')
                || character == '_') {
                end++;
                continue;
            }
            break;
        }
        if (end == 0) return GENERIC_CODE;
        String candidate = value.substring(0, end);
        return candidate.indexOf('_') < 0 ? GENERIC_CODE : candidate;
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
        PAYLOAD_TOO_LARGE,
        UNPROCESSABLE_ENTITY,
        SERVICE_UNAVAILABLE
    }
}
