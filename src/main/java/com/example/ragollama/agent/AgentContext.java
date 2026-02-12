package com.example.ragollama.agent;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public record AgentContext(
        UUID sessionId,
        Map<String, Object> payload
) {
    public AgentContext(Map<String, Object> payload) {
        this(null, payload);
    }

    public AgentContext withSessionId(UUID sessionId) {
        return new AgentContext(sessionId, this.payload);
    }

    public static Builder builder() {
        return new Builder();
    }

    public <T> Optional<T> getPayloadValue(String key, Class<T> type) {
        Object value = payload.get(key);
        if (type.isInstance(value)) {
            return Optional.of(type.cast(value));
        }
        return Optional.empty();
    }

    public static class Builder {
        private UUID sessionId;
        private Map<String, Object> payload;

        public Builder sessionId(UUID sessionId) {
            this.sessionId = sessionId;
            return this;
        }

        public Builder payload(Map<String, Object> payload) {
            this.payload = payload;
            return this;
        }

        public AgentContext build() {
            return new AgentContext(sessionId, payload);
        }
    }
}
