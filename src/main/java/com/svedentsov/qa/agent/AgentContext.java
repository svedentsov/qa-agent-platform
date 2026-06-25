package com.svedentsov.qa.agent;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public record AgentContext(UUID sessionId, String traceId, Map<String, Object> payload) {

    public AgentContext {
        payload = payload != null ? payload : new HashMap<>();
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
}
