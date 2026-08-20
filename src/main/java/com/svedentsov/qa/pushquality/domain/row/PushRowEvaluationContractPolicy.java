package com.svedentsov.qa.pushquality.domain.row;

import java.util.Objects;
import java.util.UUID;

/**
 * Canonical validation policy for row-evaluation commands and resources.
 */
public final class PushRowEvaluationContractPolicy {

    private PushRowEvaluationContractPolicy() {
    }

    public static void requireGeneration(long value) {
        if (value < 0 || value > 999_999_999L) {
            throw new IllegalArgumentException(
                "operationGeneration must be within [0, 999999999]"
            );
        }
    }

    public static void requireRoute(
        UUID projectId,
        UUID runId,
        UUID rowId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "sourceRunId");
        Objects.requireNonNull(rowId, "sourceRowId");
    }

    public static String requiredContent(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        if (value.codePoints().anyMatch(character ->
            Character.isISOControl(character)
                && character != '\n'
                && character != '\r'
                && character != '\t')) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    public static String bounded(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim();
        if (normalized.length() > maximum
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String optionalBounded(
        String value,
        String field,
        int maximum
    ) {
        return value == null ? null : bounded(value, field, maximum);
    }

    public static String machineCode(String value, String field) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    public static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be lowercase SHA-256"
            );
        }
    }

    public static void optionalHash(String value, String field) {
        if (value != null) {
            requireHash(value, field);
        }
    }
}
