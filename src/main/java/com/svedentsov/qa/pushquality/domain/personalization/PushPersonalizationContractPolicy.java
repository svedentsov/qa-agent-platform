package com.svedentsov.qa.pushquality.domain.personalization;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts.OutcomeType;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts.NO_SEND_ACTION_REF;

/**
 * Canonical validation policy for the personalization contract vertical.
 * Public DTO names remain in the wire-stable
 * {@code PushPersonalizationContracts} container, while normalization and
 * invariants have one owner.
 */
public final class PushPersonalizationContractPolicy {

    private static final Pattern CODE =
            Pattern.compile("^[A-Z][A-Z0-9_]{0,79}$");
    private static final Pattern REFERENCE =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$");
    private static final Pattern HASH =
            Pattern.compile("^[0-9a-f]{64}$");
    private static final BigDecimal MAX_FEATURE =
            new BigDecimal("1000000000");
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE = BigDecimal.ONE;

    private PushPersonalizationContractPolicy() {
    }

    public static BigDecimal outcomeValue(
            OutcomeType type,
            BigDecimal value
    ) {
        BigDecimal result = nonNegativeDecimalOrNull(value, "value");
        if (result == null) {
            result = ONE;
        }
        if (type != OutcomeType.REVENUE && result.compareTo(ONE) > 0) {
            throw new IllegalArgumentException(
                    "Binary outcome value cannot exceed one"
            );
        }
        return result;
    }

    public static String requireNoSend(String value) {
        if (!NO_SEND_ACTION_REF.equals(value)) {
            throw new IllegalArgumentException(
                    "no-send actionRef must be NO_SEND"
            );
        }
        return value;
    }

    public static <T> List<T> bounded(
            List<T> values,
            int maximum,
            String field
    ) {
        List<T> result = List.copyOf(
                values == null ? List.of() : values
        );
        if (result.size() > maximum
                || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        return result;
    }

    public static List<String> codes(
            List<String> values,
            int maximum,
            String field
    ) {
        List<String> result = bounded(values, maximum, field).stream()
                .map(value -> code(value, field))
                .toList();
        if (result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException(field + " must be unique");
        }
        return result;
    }

    public static Map<String, BigDecimal> numericFeatures(
            Map<String, BigDecimal> values,
            int maximum,
            String field
    ) {
        Map<String, BigDecimal> source = values == null
                ? Map.of()
                : values;
        if (source.size() > maximum
                || source.entrySet().stream().anyMatch(
                entry -> entry.getKey() == null
                        || entry.getValue() == null
        )) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        Map<String, BigDecimal> sorted = new TreeMap<>();
        source.forEach((key, value) -> sorted.put(
                code(key, field),
                boundedDecimal(
                        value,
                        MAX_FEATURE.negate(),
                        MAX_FEATURE,
                        field
                )
        ));
        return Map.copyOf(sorted);
    }

    public static <T> void unique(
            List<T> values,
            Function<T, String> key,
            String field
    ) {
        Set<String> seen = new HashSet<>();
        if (values.stream()
                .map(key)
                .anyMatch(value -> !seen.add(value))) {
            throw new IllegalArgumentException(field + " must be unique");
        }
    }

    public static <T> void uniqueNonNull(
            List<T> values,
            Function<T, UUID> key,
            String field
    ) {
        Set<UUID> seen = new HashSet<>();
        if (values.stream()
                .map(key)
                .filter(Objects::nonNull)
                .anyMatch(value -> !seen.add(value))) {
            throw new IllegalArgumentException(field + " must be unique");
        }
    }

    public static String nullableLanguageTag(String value) {
        if (value == null) {
            return null;
        }
        String normalized = text(value, "locale", 40);
        if (!normalized.matches(
                "^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}$"
        )) {
            throw new IllegalArgumentException("locale is invalid");
        }
        return normalized;
    }

    public static String nullableCode(String value, String field) {
        return value == null ? null : code(value, field);
    }

    public static String code(String value, String field) {
        String normalized = text(value, field, 80)
                .toUpperCase(Locale.ROOT);
        if (!CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String reference(String value, String field) {
        String normalized = text(value, field, 160);
        if (!REFERENCE.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String text(
            String value,
            String field,
            int maximum
    ) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim();
        if (normalized.isEmpty()
                || normalized.length() > maximum
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String hash(String value, String field) {
        if (value == null || !HASH.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256"
            );
        }
        return value;
    }

    public static String nullableHash(String value, String field) {
        return value == null ? null : hash(value, field);
    }

    public static void generation(long value) {
        if (value < 0 || value > 999_999_999L) {
            throw new IllegalArgumentException(
                    "operationGeneration must be within [0, 999999999]"
            );
        }
    }

    public static int positive(int value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    public static long nonNegative(long value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(
                    field + " must not be negative"
            );
        }
        return value;
    }

    public static BigDecimal probability(
            BigDecimal value,
            String field,
            boolean allowZero
    ) {
        BigDecimal result = boundedDecimal(value, ZERO, ONE, field);
        if (!allowZero && result.signum() == 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return result;
    }

    public static BigDecimal boundedDecimal(
            BigDecimal value,
            BigDecimal minimum,
            BigDecimal maximum,
            String field
    ) {
        if (value == null
                || value.scale() > 12
                || value.compareTo(minimum) < 0
                || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.stripTrailingZeros();
    }

    public static BigDecimal decimalOrNull(
            BigDecimal value,
            String field
    ) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.scale() > 12
                || normalized.abs().compareTo(
                new BigDecimal("1000000000000000")
        ) > 0) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static BigDecimal nonNegativeDecimalOrNull(
            BigDecimal value,
            String field
    ) {
        BigDecimal result = decimalOrNull(value, field);
        if (result != null && result.signum() < 0) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }
}
