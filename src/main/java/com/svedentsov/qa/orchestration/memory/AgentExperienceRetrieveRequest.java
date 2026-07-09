package com.svedentsov.qa.orchestration.memory;

import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Experience Retrieve Request, передаваемый внутри контура памяти опыта агентов.
 */
public record AgentExperienceRetrieveRequest(
        UUID taskId,
        String tenantId,
        String projectId,
        String domain,
        String agentId,
        String runtimeMode,
        String query,
        Integer limit,
        Double minConfidence,
        Boolean includeDraft
) {
}
