package com.svedentsov.qa.orchestration.runtime.source.tool;

import java.util.Objects;

/** Safe failure contract. Argument values and storage details are deliberately not retained. */
public final class SourceToolException extends RuntimeException {

    private final SourceToolFailureCode code;
    private final String field;

    public SourceToolException(SourceToolFailureCode code, String message, String field) {
        this(code, message, field, null);
    }

    public SourceToolException(
            SourceToolFailureCode code,
            String message,
            String field,
            Throwable cause
    ) {
        super(requireMessage(message), cause);
        this.code = Objects.requireNonNull(code, "code");
        this.field = normalize(field);
    }

    public SourceToolFailureCode code() {
        return code;
    }

    public String field() {
        return field;
    }

    public boolean repairable() {
        return code.repairable();
    }

    public boolean retryable() {
        return code.retryable();
    }

    public static SourceToolException invalidArguments(String field, String message) {
        return new SourceToolException(SourceToolFailureCode.INVALID_ARGUMENTS, message, field);
    }

    private static String requireMessage(String value) {
        String normalized = normalize(value);
        if (normalized == null) {
            throw new IllegalArgumentException("message must not be blank");
        }
        return normalized;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
