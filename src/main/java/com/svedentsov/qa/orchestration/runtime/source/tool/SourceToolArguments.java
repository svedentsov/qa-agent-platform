package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Collections;

/** Strict JSON-like argument decoding shared by native calls and the JSON planner fallback. */
final class SourceToolArguments {

    private static final Set<String> TRANSPORT_KEYS = Set.of(
            AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL,
            AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID,
            AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME,
            AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID,
            AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID,
            "target",
            "rationale"
    );
    private static final Set<String> SELECTOR_KEYS = Set.of(
            "sourceId", "versionId", "exactNameOrAlias", "expectedContentHash"
    );

    private SourceToolArguments() {
    }

    static ListArguments list(Map<String, Object> raw) {
        Map<String, Object> values = normalized(raw, Set.of("limit", "cursor"));
        return new ListArguments(
                requiredInt(values, "limit", 1, 50),
                optionalString(values, "cursor", 1, 256)
        );
    }

    static ResolveArguments resolve(Map<String, Object> raw) {
        Map<String, Object> values = normalized(raw, SELECTOR_KEYS);
        return new ResolveArguments(selector(values));
    }

    static ReadArguments read(Map<String, Object> raw) {
        Set<String> allowed = union(SELECTOR_KEYS, Set.of("offset", "maxBytes", "maxTokens"));
        Map<String, Object> values = normalized(raw, allowed);
        return new ReadArguments(
                selector(values),
                optionalInt(values, "offset", 0, 50_000_000, 0),
                requiredInt(values, "maxBytes", 1, 16_000),
                requiredInt(values, "maxTokens", 1, 1_000)
        );
    }

    static SearchArguments search(Map<String, Object> raw) {
        Set<String> allowed = union(
                SELECTOR_KEYS,
                Set.of("query", "method", "limit", "maxBytes", "maxTokens")
        );
        Map<String, Object> values = normalized(raw, allowed);
        return new SearchArguments(
                selector(values),
                requiredString(values, "query", 1, 1_000),
                SourceToolSearchMethod.from(values.get("method")),
                requiredInt(values, "limit", 1, 10),
                requiredInt(values, "maxBytes", 1, 16_000),
                requiredInt(values, "maxTokens", 1, 1_000)
        );
    }

    private static SourceToolSelector selector(Map<String, Object> values) {
        return new SourceToolSelector(
                optionalUuid(values, "sourceId"),
                optionalUuid(values, "versionId"),
                optionalString(values, "exactNameOrAlias", 1, 1_024),
                optionalString(values, "expectedContentHash", 64, 64)
        );
    }

    private static Map<String, Object> normalized(Map<String, Object> raw, Set<String> allowed) {
        Map<String, Object> values = new LinkedHashMap<>(raw == null ? Map.of() : raw);
        TRANSPORT_KEYS.forEach(values::remove);
        for (String key : values.keySet()) {
            if (key == null || !allowed.contains(key)) {
                throw SourceToolException.invalidArguments(
                        "arguments",
                        "The source tool received an unsupported argument."
                );
            }
        }
        return Collections.unmodifiableMap(values);
    }

    private static String requiredString(
            Map<String, Object> values,
            String key,
            int minimum,
            int maximum
    ) {
        String value = optionalString(values, key, minimum, maximum);
        if (value == null) {
            throw SourceToolException.invalidArguments(key, key + " is required.");
        }
        return value;
    }

    private static String optionalString(
            Map<String, Object> values,
            String key,
            int minimum,
            int maximum
    ) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof CharSequence)) {
            throw SourceToolException.invalidArguments(key, key + " must be a string.");
        }
        String value = raw.toString().trim();
        if (value.length() < minimum || value.length() > maximum) {
            throw SourceToolException.invalidArguments(
                    key,
                    key + " length must be between " + minimum + " and " + maximum + "."
            );
        }
        return value;
    }

    private static UUID optionalUuid(Map<String, Object> values, String key) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof UUID uuid) {
            return uuid;
        }
        if (!(raw instanceof CharSequence)) {
            throw SourceToolException.invalidArguments(key, key + " must be a UUID string.");
        }
        try {
            return UUID.fromString(raw.toString().trim());
        } catch (IllegalArgumentException error) {
            throw SourceToolException.invalidArguments(key, key + " must be a UUID string.");
        }
    }

    private static int requiredInt(
            Map<String, Object> values,
            String key,
            int minimum,
            int maximum
    ) {
        if (!values.containsKey(key) || values.get(key) == null) {
            throw SourceToolException.invalidArguments(key, key + " is required.");
        }
        return intValue(values.get(key), key, minimum, maximum);
    }

    private static int optionalInt(
            Map<String, Object> values,
            String key,
            int minimum,
            int maximum,
            int fallback
    ) {
        return values.get(key) == null
                ? fallback
                : intValue(values.get(key), key, minimum, maximum);
    }

    private static int intValue(Object raw, String key, int minimum, int maximum) {
        long value;
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long) {
            value = ((Number) raw).longValue();
        } else if (raw instanceof BigInteger integer) {
            try {
                value = integer.longValueExact();
            } catch (ArithmeticException error) {
                throw SourceToolException.invalidArguments(key, key + " is outside the allowed range.");
            }
        } else if (raw instanceof BigDecimal decimal) {
            try {
                value = decimal.longValueExact();
            } catch (ArithmeticException error) {
                throw SourceToolException.invalidArguments(key, key + " must be an integer.");
            }
        } else {
            throw SourceToolException.invalidArguments(key, key + " must be an integer.");
        }
        if (value < minimum || value > maximum) {
            throw SourceToolException.invalidArguments(
                    key,
                    key + " must be between " + minimum + " and " + maximum + "."
            );
        }
        return (int) value;
    }

    private static Set<String> union(Set<String> left, Set<String> right) {
        Set<String> result = new HashSet<>(left);
        result.addAll(right);
        return Set.copyOf(result);
    }

    record ListArguments(int limit, String cursor) {
    }

    record ResolveArguments(SourceToolSelector selector) {
    }

    record ReadArguments(
            SourceToolSelector selector,
            int offset,
            int maxBytes,
            int maxTokens
    ) {
        int maxCharacters() {
            return Math.min(4_000, Math.min(maxBytes, Math.multiplyExact(maxTokens, 4)));
        }
    }

    record SearchArguments(
            SourceToolSelector selector,
            String query,
            SourceToolSearchMethod method,
            int limit,
            int maxBytes,
            int maxTokens
    ) {
        int maxAggregateCharacters() {
            return Math.min(16_000, Math.min(maxBytes, Math.multiplyExact(maxTokens, 4)));
        }

        int maxCharactersPerHit() {
            return Math.max(1, Math.min(4_000, maxAggregateCharacters() / limit));
        }
    }
}
