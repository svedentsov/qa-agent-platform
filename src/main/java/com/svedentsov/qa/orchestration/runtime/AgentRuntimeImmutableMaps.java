package com.svedentsov.qa.orchestration.runtime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Внутренние копии основанных на {@code Map} контрактов агентской среды, допускающих устаревшие JSON null-значения.
 */
public final class AgentRuntimeImmutableMaps {

    private AgentRuntimeImmutableMaps() {
    }

    public static Map<String, Object> copyNullableValues(Map<String, Object> source) {
        return copyNestedNullableValues(source);
    }

    public static Map<String, Object> copyNullableValuesOrNull(Map<String, Object> source) {
        return source == null ? null : copyNullableValues(source);
    }

    public static Map<String, Object> copyNonNullValues(Map<String, Object> source) {
        return copyNestedNonNullValues(source);
    }

    public static Map<String, Object> copyNestedNonNullValues(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null) {
                result.put(key, copyNestedNullableValue(value));
            }
        });
        return Collections.unmodifiableMap(result);
    }

    public static Map<String, Object> copyStringKeys(Map<?, ?> source) {
        return copyNestedStringKeys(source);
    }

    public static Map<String, Object> copyNestedStringKeys(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), copyNestedStringKeyValue(value));
            }
        });
        return Collections.unmodifiableMap(result);
    }

    public static Map<String, Object> copyNestedNullableValues(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, copyNestedNullableValue(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object copyNestedStringKeyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return copyNestedStringKeys(map);
        }
        if (value instanceof java.util.List<?> list) {
            return list.stream().map(AgentRuntimeImmutableMaps::copyNestedStringKeyValue).toList();
        }
        return value;
    }

    private static Object copyNestedNullableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> nested.put(String.valueOf(key), copyNestedNullableValue(nestedValue)));
            return Collections.unmodifiableMap(nested);
        }
        if (value instanceof java.util.List<?> list) {
            return list.stream().map(AgentRuntimeImmutableMaps::copyNestedNullableValue).toList();
        }
        return value;
    }
}
