package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.regex.Pattern;

final class DelegationValidation {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private DelegationValidation() {
    }

    static String text(String value, String name, int maxLength) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(name + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }

    static String fingerprint(String value, String name) {
        String normalized = text(value, name, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hex digest");
        }
        return normalized;
    }

    static String jsonObject(String value, String name) {
        String normalized = text(value, name, Integer.MAX_VALUE);
        if (!normalized.startsWith("{") || !normalized.endsWith("}")) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        return normalized;
    }
}
