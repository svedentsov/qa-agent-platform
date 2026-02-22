package com.example.ragollama.agent.history.dto;

import com.example.ragollama.agent.history.AgentExecutionHistory;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для передачи истории запусков агентов через API.
 */
public record AgentExecutionHistoryDto(
        UUID id,
        String agentName,
        String pipelineName,
        UUID executionId,
        String status,
        Map<String, Object> inputPayload,
        Map<String, Object> outputResult,
        String summary,
        String errorMessage,
        Long durationMs,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        OffsetDateTime createdAt
) {
    /**
     * Создать DTO из сущности.
     */
    public static AgentExecutionHistoryDto fromEntity(AgentExecutionHistory entity) {
        return new AgentExecutionHistoryDto(
                entity.getId(),
                entity.getAgentName(),
                entity.getPipelineName(),
                entity.getExecutionId(),
                entity.getStatus() != null ? entity.getStatus().name() : null,
                entity.getInputPayload(),
                entity.getOutputResult(),
                entity.getSummary(),
                entity.getErrorMessage(),
                entity.getDurationMs(),
                entity.getStartedAt(),
                entity.getCompletedAt(),
                entity.getCreatedAt()
        );
    }
}