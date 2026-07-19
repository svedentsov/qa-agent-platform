package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

final class VerificationContracts {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private VerificationContracts() {
    }

    static UUID uuid(UUID value, String name) {
        if (value == null) {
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

    static String token(String value, String name) {
        String result = text(value, name, 160);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(name + " имеет недопустимый формат");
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

    static Instant instant(Instant value, String name) {
        if (value == null) {
            throw new IllegalArgumentException("Не указан " + name);
        }
        return value;
    }

    static long version(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("Версия не может быть отрицательной");
        }
        return value;
    }
}
