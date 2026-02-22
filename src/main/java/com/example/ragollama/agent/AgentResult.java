package com.example.ragollama.agent;

import java.util.Map;

public record AgentResult(
        String agentName,
        Status status,
        String summary,
        Map<String, Object> details
) {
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
        return new AgentResult(null, Status.SUCCESS, "Success", details);
    }

    /**
     * Создаёт успешный результат с именем агента.
     */
    public static AgentResult success(String agentName, Map<String, Object> details) {
        return new AgentResult(agentName, Status.SUCCESS, "Success", details);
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
        return new AgentResult(null, Status.PENDING, "Pending approval", details);
    }

    /**
     * Создаёт результат в ожидании с именем агента.
     */
    public static AgentResult pending(String agentName, Map<String, Object> details) {
        return new AgentResult(agentName, Status.PENDING, "Pending approval", details);
    }
}