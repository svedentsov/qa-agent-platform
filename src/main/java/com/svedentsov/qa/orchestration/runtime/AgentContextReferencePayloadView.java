package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.Map;

/**
 * Нормализованное представление основанной на {@code Map} полезной нагрузки, из которой агентская среда извлекает контекстные ссылки.
 *
 * <p>Класс оставляет саму полезную нагрузку совместимой с JSON и {@code Map}, но централизует преобразование ключей
 * в строки и выбор первого непустого значения-псевдонима.</p>
 */
record AgentContextReferencePayloadView(Map<String, Object> values) {

    AgentContextReferencePayloadView {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    static AgentContextReferencePayloadView empty() {
        return new AgentContextReferencePayloadView(Map.of());
    }

    static AgentContextReferencePayloadView from(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return empty();
        }
        return new AgentContextReferencePayloadView(AgentRuntimeImmutableMaps.copyStringKeys(raw));
    }

    boolean isEmpty() {
        return values.isEmpty();
    }

    Object value(String key) {
        return key == null ? null : values.get(key);
    }

    Map<String, Object> mapValue(String key) {
        return from(value(key)).values();
    }

    String firstText(String... keys) {
        if (keys == null) {
            return null;
        }
        Object[] valuesByKey = new Object[keys.length];
        for (int i = 0; i < keys.length; i++) {
            valuesByKey[i] = value(keys[i]);
        }
        String value = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(valuesByKey);
        return value == null || value.isBlank() ? null : value;
    }
}
