package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

final class ReadinessContracts {
    private static final UUID ZERO_UUID = new UUID(0L, 0L);
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern COMMIT = Pattern.compile("(?:[0-9a-f]{40}|[0-9a-f]{64})");

    private ReadinessContracts() {
    }

    static UUID uuid(UUID value, String name) {
        if (value == null || ZERO_UUID.equals(value)) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        return value;
    }

    static String text(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        String result = value.trim();
        if (result.length() > maxLength) {
            throw new IllegalArgumentException(name + " превышает " + maxLength + " символов");
        }
        return result;
    }

    static String optionalText(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String result = value.trim();
        if (result.length() > maxLength) {
            throw new IllegalArgumentException("Значение превышает " + maxLength + " символов");
        }
        return result;
    }

    static String hash(String value, String name) {
        String result = text(value, name, 64).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(name + " должен быть SHA-256");
        }
        return result;
    }

    static String optionalHash(String value, String name) {
        return value == null || value.isBlank() ? "" : hash(value, name);
    }

    static String optionalCommit(String value, String name) {
        String result = optionalText(value, 64).toLowerCase(Locale.ROOT);
        if (!result.isEmpty() && !COMMIT.matcher(result).matches()) {
            throw new IllegalArgumentException(name + " должен быть идентификатором коммита");
        }
        return result;
    }

    static int positive(int value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " должен быть положительным");
        }
        return value;
    }

    static long positive(long value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " должен быть положительным");
        }
        return value;
    }

    static Instant instant(Instant value, String name) {
        if (value == null) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        return value;
    }
}
