package com.svedentsov.qa.pushquality.domain.metrics;

import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricValueType;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Canonical validation and identity policy for metric/filter contracts. */
public final class PushMetricContractPolicy {

    public static final int MAX_VALUES_PER_FACET = 100;

    private PushMetricContractPolicy() {
    }

    public static void validateMetricPayload(
            MetricValueType valueType,
            Map<String, Object> payload
    ) {
        List<String> required = switch (valueType) {
            case SCALAR -> List.of("value");
            case RATE -> List.of("value", "numerator", "denominator");
            case HISTOGRAM -> List.of(
                    "bucketSetVersion",
                    "buckets",
                    "underflow",
                    "overflow"
            );
            case QUANTILES -> List.of(
                    "quantileMethodVersion",
                    "p10",
                    "p50",
                    "p90",
                    "sampleCount"
            );
            case CATEGORY_SERIES -> List.of("taxonomyVersion", "buckets");
            case TIME_SERIES -> List.of("points");
            case TABLE_REFERENCE -> List.of(
                    "tableUrl",
                    "stableSort",
                    "totalRowCount"
            );
        };
        if (!payload.keySet().containsAll(required)
                || required.stream().anyMatch(key -> payload.get(key) == null)) {
            throw new IllegalArgumentException(
                    "metric union payload is incomplete for " + valueType
            );
        }
    }

    public static void put(
            Map<String, Object> target,
            String name,
            Collection<?> values
    ) {
        if (values != null && !values.isEmpty()) {
            target.put(name, List.copyOf(values));
        }
    }

    public static List<String> enums(
            Collection<String> values,
            Set<String> allowed,
            String name
    ) {
        List<String> normalized = codes(values, name, true);
        if (!allowed.containsAll(normalized)) {
            throw new IllegalArgumentException(
                    name + " contains an unknown value"
            );
        }
        return normalized;
    }

    public static List<String> codes(
            Collection<String> values,
            String name,
            boolean upper
    ) {
        TreeSet<String> normalized = new TreeSet<>();
        if (values != null) {
            if (values.size() > MAX_VALUES_PER_FACET) {
                throw new IllegalArgumentException(
                        "FILTER_CARDINALITY_EXCEEDED:" + name
                );
            }
            for (String value : values) {
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException(
                            "EMPTY_FILTER_VALUE:" + name
                    );
                }
                String candidate = value.trim();
                candidate = upper
                        ? candidate.toUpperCase(Locale.ROOT)
                        : candidate.toLowerCase(Locale.ROOT);
                if (!candidate.matches("[A-Z][A-Z0-9_.:-]{0,99}")) {
                    throw new IllegalArgumentException(
                            name + " contains an invalid value"
                    );
                }
                normalized.add(candidate);
            }
        }
        return List.copyOf(normalized);
    }

    public static List<String> languages(Collection<String> values) {
        TreeSet<String> normalized = new TreeSet<>();
        if (values != null) {
            if (values.size() > MAX_VALUES_PER_FACET) {
                throw new IllegalArgumentException(
                        "FILTER_CARDINALITY_EXCEEDED:languages"
                );
            }
            for (String value : values) {
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException(
                            "EMPTY_FILTER_VALUE:languages"
                    );
                }
                String candidate = value.trim().toLowerCase(Locale.ROOT);
                if (!candidate.matches(
                        "[a-z]{2,8}(-[a-z0-9]{2,8}){0,2}"
                )) {
                    throw new IllegalArgumentException(
                            "languages contains an invalid value"
                    );
                }
                normalized.add(candidate);
            }
        }
        return List.copyOf(normalized);
    }

    public static List<UUID> uuids(Collection<UUID> values) {
        if (values == null) {
            return List.of();
        }
        if (values.size() > MAX_VALUES_PER_FACET) {
            throw new IllegalArgumentException(
                    "FILTER_CARDINALITY_EXCEEDED:clusterIds"
            );
        }
        return List.copyOf(new TreeSet<>(values));
    }

    public static BigDecimal score(BigDecimal value, String name) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(
                    name + " must be between zero and 100"
            );
        }
        return value.stripTrailingZeros();
    }

    public static String canonical(List<String> parts) {
        StringBuilder value = new StringBuilder();
        for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            value.append(bytes.length).append(':').append(part);
        }
        return value.toString();
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not hash Push Quality metric identity",
                    exception
            );
        }
    }

    public static UUID stableSnapshotId(String tokenHash) {
        hash(tokenHash, "tokenHash");
        byte[] bytes = HexFormat.of().parseHex(tokenHash);
        bytes[6] = (byte) ((bytes[6] & 0x0f) | 0x80);
        bytes[8] = (byte) ((bytes[8] & 0x3f) | 0x80);
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    public static void hash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    name + " must be lowercase SHA-256"
            );
        }
    }

    public static String code(
            String value,
            String name,
            int maximum,
            boolean mixedCase
    ) {
        String normalized = bounded(value, name, maximum);
        String pattern = mixedCase
                ? "[A-Za-z0-9][A-Za-z0-9_.:-]*"
                : "[a-z][a-z0-9_]*";
        if (!normalized.matches(pattern)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    public static String nullableCode(
            String value,
            String name,
            int maximum,
            boolean mixedCase
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return code(value, name, maximum, mixedCase);
    }

    public static String bounded(
            String value,
            String name,
            int maximum
    ) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        String normalized = value.trim();
        if (normalized.length() > maximum
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }
}
