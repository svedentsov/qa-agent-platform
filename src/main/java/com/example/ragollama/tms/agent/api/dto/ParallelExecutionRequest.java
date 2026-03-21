package com.example.ragollama.tms.agent.api.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Запрос на параллельное выполнение нескольких агентов.
 */
public record ParallelExecutionRequest(
        List<String> agentNames,
        UUID testCaseId,
        UUID projectId,
        Map<String, Object> input
) {
}