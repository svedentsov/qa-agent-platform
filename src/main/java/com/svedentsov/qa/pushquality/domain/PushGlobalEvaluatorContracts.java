package com.svedentsov.qa.pushquality.domain;

import java.util.Objects;

/** Shared identity and lifecycle primitives for the single global catalog. */
public final class PushGlobalEvaluatorContracts {

    private PushGlobalEvaluatorContracts() {
    }

    public enum LifecycleState {
        DRAFT,
        ACTIVE,
        ARCHIVED
    }

    public static String evaluatorCode(String value) {
        String normalized = required(value, "evaluatorCode", 120);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new IllegalArgumentException("Invalid evaluator code");
        }
        return normalized;
    }

    public static String required(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
