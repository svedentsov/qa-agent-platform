package com.example.ragollama.tms.api.dto.agent;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Запрос на выполнение агента.
 */
public record AgentExecutionRequest(
        UUID testCaseId,
        UUID projectId,
        List<UUID> testCaseIds,
        String mode,
        Map<String, Object> input
) {
}
