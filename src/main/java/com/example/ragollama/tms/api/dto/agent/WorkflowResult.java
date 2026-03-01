package com.example.ragollama.tms.api.dto.agent;

import com.example.ragollama.agent.AgentResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Результат выполнения workflow агентов.
 */
public record WorkflowResult(
        String workflowType,
        UUID testCaseId,
        UUID projectId,
        String executionMode,
        List<Map<String, Object>> steps,
        Map<String, AgentResult> results,
        boolean success,
        String completedAt,
        List<String> recommendations
) {
}