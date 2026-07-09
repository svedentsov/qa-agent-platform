package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.List;
import java.util.Map;

/**
 * Неизменяемый снимок аргументов решения агентской среды.
 *
 * <p>Используется там, где трасса, контекст подтверждения или контекст возобновления должны
 * видеть только безопасную копию аргументов без прямого доступа к изменяемой или устаревшей
 * JSON-map. Null-значения сохраняются, потому что часть сохраненных контрактов
 * приходит из JSON и должна проходить туда и обратно без потери ключей.</p>
 */
public record AgentRuntimeDecisionArgumentsSnapshot(Map<String, Object> values) {

    public AgentRuntimeDecisionArgumentsSnapshot {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    public static AgentRuntimeDecisionArgumentsSnapshot from(AgentRuntimeDecision decision) {
        return new AgentRuntimeDecisionArgumentsSnapshot(
                decision == null ? Map.of() : decision.arguments()
        );
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public List<String> keys() {
        return values.keySet().stream().sorted().toList();
    }

    public Object value(String key) {
        return key == null ? null : values.get(key);
    }

    public boolean contains(String key) {
        return key != null && values.containsKey(key);
    }

    public String stringValue(String key) {
        Object value = value(key);
        return stringValueOrNull(value);
    }

    public List<?> listValue(String key) {
        Object value = value(key);
        return value instanceof List<?> list ? List.copyOf(list) : List.of();
    }

    public boolean booleanValue(String key) {
        return booleanValueOf(value(key));
    }

    public Integer integerValue(String key, Integer fallback) {
        Object value = value(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return Integer.parseInt(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public int boundedIntegerValue(String key, int fallback, int min, int max) {
        int parsed = integerValue(key, fallback);
        return Math.max(min, Math.min(max, parsed));
    }

    public Double doubleValue(String key, Double fallback) {
        Object value = value(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return Double.parseDouble(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public String firstTextByKeys(String... keys) {
        if (keys == null) {
            return "";
        }
        Object[] valuesByKey = new Object[keys.length];
        for (int i = 0; i < keys.length; i++) {
            valuesByKey[i] = value(keys[i]);
        }
        return firstNonBlank(valuesByKey);
    }

    public static String firstNonBlank(Object... values) {
        if (values == null) {
            return "";
        }
        for (Object value : values) {
            String text = stringValueOrNull(value);
            if (text != null && !text.isBlank()) {
                return text.trim();
            }
        }
        return "";
    }

    public static boolean booleanValueOf(Object value) {
        return Boolean.TRUE.equals(value) || Boolean.parseBoolean(stringValueOrNull(value));
    }

    public static String stringValueOrNull(Object value) {
        return AgentRuntimeRequestInputValues.stringValue(value);
    }
}
