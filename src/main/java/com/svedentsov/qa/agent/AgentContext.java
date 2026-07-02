package com.svedentsov.qa.agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public record AgentContext(UUID sessionId, String traceId, Map<String, Object> payload) {

    public AgentContext {
        payload = immutablePayload(payload);
    }

    public AgentContext(Map<String, Object> payload) {
        this(null, null, payload);
    }

    public AgentContext withSessionId(UUID sessionId) {
        return new AgentContext(sessionId, this.traceId, this.payload);
    }

    public AgentContext withTraceId(String traceId) {
        return new AgentContext(this.sessionId, traceId, this.payload);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Получает значение из payload по ключу.
     */
    public Object getInput(String key) {
        return payload != null ? payload.get(key) : null;
    }

    /**
     * Получает значение из payload по ключу с значением по умолчанию.
     */
    public Object getInputOrDefault(String key, Object defaultValue) {
        if (payload == null || !payload.containsKey(key)) {
            return defaultValue;
        }
        Object value = payload.get(key);
        return value != null ? value : defaultValue;
    }

    /**
     * Получает значение из payload по ключу с типизацией.
     */
    public <T> Optional<T> getPayloadValue(String key, Class<T> type) {
        Object value = payload != null ? payload.get(key) : null;
        if (type.isInstance(value)) {
            return Optional.of(type.cast(value));
        }
        return Optional.empty();
    }

    public static class Builder {
        private UUID sessionId;
        private String traceId;
        private Map<String, Object> payload = new HashMap<>();

        public Builder sessionId(UUID sessionId) {
            this.sessionId = sessionId;
            return this;
        }

        public Builder traceId(String traceId) {
            this.traceId = traceId;
            return this;
        }

        public Builder payload(Map<String, Object> payload) {
            this.payload = payload != null ? payload : new HashMap<>();
            return this;
        }

        /**
         * Добавляет одно значение в payload.
         */
        public Builder input(String key, Object value) {
            if (this.payload == null) {
                this.payload = new HashMap<>();
            }
            this.payload.put(key, value);
            return this;
        }

        /**
         * Добавляет все значения из карты в payload.
         */
        public Builder inputs(Map<String, Object> inputs) {
            if (this.payload == null) {
                this.payload = new HashMap<>();
            }
            if (inputs != null) {
                this.payload.putAll(inputs);
            }
            return this;
        }

        public AgentContext build() {
            return new AgentContext(sessionId, traceId, payload);
        }
    }

    private static Map<String, Object> immutablePayload(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, immutableValue(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return immutableMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            list.forEach(item -> result.add(immutableValue(item)));
            return Collections.unmodifiableList(result);
        }
        if (value instanceof Set<?> set) {
            Set<Object> result = new LinkedHashSet<>();
            set.forEach(item -> result.add(immutableValue(item)));
            return Collections.unmodifiableSet(result);
        }
        return value;
    }

    private static Map<?, ?> immutableMap(Map<?, ?> source) {
        if (source.isEmpty()) {
            return Map.of();
        }
        Map<Object, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, immutableValue(value)));
        return Collections.unmodifiableMap(result);
    }
}
