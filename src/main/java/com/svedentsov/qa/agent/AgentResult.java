package com.svedentsov.qa.agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record AgentResult(
        String agentName,
        Status status,
        String summary,
        Map<String, Object> details
) {
    public AgentResult {
        details = immutableDetails(details);
    }

    public enum Status {
        SUCCESS,
        FAILURE,
        PENDING
    }

    public Map<String, Object> data() {
        return details;
    }

    /**
     * Создаёт успешный результат.
     */
    public static AgentResult success(Map<String, Object> details) {
        return new AgentResult(null, Status.SUCCESS, "Успешно", details);
    }

    /**
     * Создаёт успешный результат с именем агента.
     */
    public static AgentResult success(String agentName, Map<String, Object> details) {
        return new AgentResult(agentName, Status.SUCCESS, "Успешно", details);
    }

    /**
     * Создаёт результат с ошибкой.
     */
    public static AgentResult failure(String message) {
        return new AgentResult(null, Status.FAILURE, message, Map.of("error", message));
    }

    /**
     * Создаёт результат с ошибкой с именем агента.
     */
    public static AgentResult failure(String agentName, String message) {
        return new AgentResult(agentName, Status.FAILURE, message, Map.of("error", message));
    }

    /**
     * Создаёт результат в ожидании.
     */
    public static AgentResult pending(Map<String, Object> details) {
        return new AgentResult(null, Status.PENDING, "Ожидает подтверждения", details);
    }

    /**
     * Создаёт результат в ожидании с именем агента.
     */
    public static AgentResult pending(String agentName, Map<String, Object> details) {
        return new AgentResult(agentName, Status.PENDING, "Ожидает подтверждения", details);
    }

    private static Map<String, Object> immutableDetails(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            for (Object item : list) {
                snapshot.add(immutableJsonValue(item));
            }
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
