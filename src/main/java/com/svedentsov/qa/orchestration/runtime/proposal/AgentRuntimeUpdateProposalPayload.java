package com.svedentsov.qa.orchestration.runtime.proposal;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Нормализованная граница карты полезной нагрузки и деталей для предложения изменений агентской среды.
 */
record AgentRuntimeUpdateProposalPayload(Map<String, Object> values) {

    AgentRuntimeUpdateProposalPayload {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(sanitize(values));
    }

    static AgentRuntimeUpdateProposalPayload from(Map<String, Object> values) {
        return new AgentRuntimeUpdateProposalPayload(values);
    }

    Map<String, Object> toMap() {
        return values;
    }

    boolean hasTruthyFlag(List<String> keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof Boolean bool && bool) {
                return true;
            }
            if (value != null) {
                String normalized = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value)
                        .trim()
                        .toLowerCase(Locale.ROOT);
                if ("true".equals(normalized) || "yes".equals(normalized) || "1".equals(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    String textFrom(List<String> keys) {
        StringBuilder builder = new StringBuilder();
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null) {
                builder.append(' ').append(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value));
            }
        }
        return builder.toString().trim();
    }

    private static Map<String, Object> sanitize(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null) {
                safe.put(key, sanitizeValue(key, value));
            }
        });
        return safe;
    }

    private static Object sanitizeValue(String key, Object value) {
        if (isSensitiveKey(key)) {
            return AgentRuntimeRedactor.REDACTED;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((nestedKey, nestedValue) -> {
                if (nestedKey != null && nestedValue != null) {
                    String safeNestedKey = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(nestedKey);
                    nested.put(safeNestedKey, sanitizeValue(safeNestedKey, nestedValue));
                }
            });
            return Collections.unmodifiableMap(nested);
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .map(item -> sanitizeValue(null, item))
                    .toList();
        }
        if (value instanceof String text) {
            return AgentRuntimeRedactor.redactText(text);
        }
        return value;
    }

    private static boolean isSensitiveKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT)
                .replace("_", "")
                .replace("-", "");
        return normalized.contains("secret")
                || normalized.contains("password")
                || normalized.contains("passwd")
                || normalized.contains("credential")
                || normalized.contains("authorization")
                || normalized.contains("apikey")
                || normalized.contains("bearer")
                || (normalized.contains("token") && !normalized.endsWith("tokens") && !normalized.endsWith("tokencount"));
    }
}
