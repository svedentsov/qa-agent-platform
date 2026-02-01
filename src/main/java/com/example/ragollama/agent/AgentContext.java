package com.example.ragollama.agent;

import java.util.Map;
import java.util.Optional;

public record AgentContext(
        Map<String, Object> payload
) {
    public <T> Optional<T> getPayloadValue(String key, Class<T> type) {
        Object value = payload.get(key);
        if (type.isInstance(value)) {
            return Optional.of(type.cast(value));
        }
        return Optional.empty();
    }
}
