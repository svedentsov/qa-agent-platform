package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/**
 * Настройки явно включаемого локального контура J6.
 *
 * <p>Содержимое хранится только в PostgreSQL, без прикладного шифрования и ключей.</p>
 */
@ConfigurationProperties("qa.orchestration.j6.local")
public record LocalJ6TestDataProperties(
        boolean enabled,
        Integer maximumRows,
        Duration maximumRetention,
        Duration policyValidity,
        String environmentId,
        String environmentLabel
) {
    public LocalJ6TestDataProperties {
        if (!enabled) {
            throw new IllegalArgumentException("J6_LOCAL_CONFIGURATION_MUST_BE_EXPLICITLY_ENABLED");
        }
        maximumRows = maximumRows == null ? 10_000 : maximumRows;
        if (maximumRows < 1 || maximumRows > 10_000) {
            throw new IllegalArgumentException("J6_LOCAL_MAXIMUM_ROWS_INVALID");
        }
        maximumRetention = bounded(maximumRetention, Duration.ofDays(7),
                Duration.ofHours(1), Duration.ofDays(30), "maximumRetention");
        policyValidity = bounded(policyValidity, Duration.ofHours(6),
                Duration.ofMinutes(5), Duration.ofHours(24), "policyValidity");
        environmentId = token(environmentId == null
                ? "j6-local-isolated" : environmentId, "environmentId", 160);
        environmentLabel = text(environmentLabel == null
                ? "Локальное изолированное хранилище синтетических данных"
                : environmentLabel, "environmentLabel", 200);
    }

    public long maximumRetentionSeconds() {
        return maximumRetention.getSeconds();
    }

    private static Duration bounded(
            Duration value,
            Duration fallback,
            Duration minimum,
            Duration maximum,
            String field
    ) {
        Duration result = value == null ? fallback : value;
        if (result.isNegative() || result.isZero()
                || result.compareTo(minimum) < 0 || result.compareTo(maximum) > 0
                || result.getNano() != 0) {
            throw new IllegalArgumentException("J6_LOCAL_DURATION_INVALID:" + field);
        }
        return result;
    }

    private static String token(String value, String field, int maximumLength) {
        String result = text(value, field, maximumLength);
        if (!result.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("J6_LOCAL_TOKEN_INVALID:" + field);
        }
        return result;
    }

    private static String text(String value, String field, int maximumLength) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximumLength || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("J6_LOCAL_TEXT_INVALID:" + field);
        }
        return result;
    }
}
