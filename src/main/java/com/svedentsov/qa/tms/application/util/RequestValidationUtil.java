package com.svedentsov.qa.tms.application.util;

import java.util.UUID;

public final class RequestValidationUtil {

    private RequestValidationUtil() {
    }

    public static UUID parseRequiredUuid(String value, String fieldName) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || normalized.isBlank()) {
            throw new IllegalArgumentException("Required uuid is missing: " + fieldName);
        }
        return parseUuidInternal(normalized, fieldName);
    }

    public static UUID parseOptionalUuid(String value, String fieldName) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || normalized.isBlank()) {
            return null;
        }
        return parseUuidInternal(normalized, fieldName);
    }

    public static UUID parseRequiredUuid(String value) {
        return parseRequiredUuid(value, "value");
    }

    public static UUID parseOptionalUuid(String value) {
        return parseOptionalUuid(value, "value");
    }

    private static UUID parseUuidInternal(String value, String fieldName) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid UUID for " + fieldName + ": " + value, e);
        }
    }
}
