package com.example.ragollama.tms.application.dto;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Результат выполнения AI-агента.
 */
public record AgentExecutionResult(
        UUID executionId,
        String agentName,
        AgentExecutionHistory.Status status,
        String summary,
        Map<String, Object> result,
        long durationMs,
        OffsetDateTime completedAt
) {
    /**
     * Создаёт результат из истории выполнения.
     */
    public static AgentExecutionResult from(AgentExecutionHistory history, AgentResult result) {
        return new AgentExecutionResult(
                history.getId(),
                history.getAgentName(),
                history.getStatus(),
                history.getSummary(),
                history.getOutputResult(),
                history.getDurationMs() != null ? history.getDurationMs() : 0,
                history.getCompletedAt()
        );
    }

    /**
     * Создаёт результат с ошибкой из истории выполнения.
     */
    public static AgentExecutionResult fromError(AgentExecutionHistory history, String errorMessage) {
        return new AgentExecutionResult(
                history.getId(),
                history.getAgentName(),
                AgentExecutionHistory.Status.FAILURE,
                errorMessage,
                Map.of("error", errorMessage),
                history.getDurationMs() != null ? history.getDurationMs() : 0,
                history.getCompletedAt()
        );
    }

    /**
     * Создаёт результат с ошибкой без истории.
     */
    public static AgentExecutionResult fromError(UUID executionId, String agentName, String errorMessage) {
        return new AgentExecutionResult(
                executionId,
                agentName,
                AgentExecutionHistory.Status.FAILURE,
                errorMessage,
                Map.of("error", errorMessage),
                0L,
                null
        );
    }

    /**
     * Создаёт пустой результат.
     */
    public static AgentExecutionResult empty(UUID executionId, String agentName) {
        return new AgentExecutionResult(
                executionId,
                agentName,
                AgentExecutionHistory.Status.FAILURE,
                "No results returned",
                Map.of(),
                0L,
                null
        );
    }

    /**
     * Проверяет, было ли выполнение успешным.
     */
    public boolean isSuccess() {
        return status == AgentExecutionHistory.Status.SUCCESS;
    }

    /**
     * Проверяет, содержит ли результат ошибку.
     */
    public boolean hasError() {
        return status == AgentExecutionHistory.Status.FAILURE;
    }
}