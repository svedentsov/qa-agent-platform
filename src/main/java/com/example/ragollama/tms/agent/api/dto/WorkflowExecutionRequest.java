package com.example.ragollama.tms.agent.api.dto;

import java.util.Map;
import java.util.UUID;

/**
 * Запрос на выполнение workflow агентов.
 */
public record WorkflowExecutionRequest(
        String workflowType,
        UUID testCaseId,
        UUID projectId,
        String mode,
        Map<String, Object> input
) {
}