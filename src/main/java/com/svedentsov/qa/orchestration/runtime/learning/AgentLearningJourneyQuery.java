package com.svedentsov.qa.orchestration.runtime.learning;

import java.time.Instant;

/**
 * Хранит компактный набор данных Agent Learning Journey Query, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningJourneyQuery(
        Instant from,
        Instant to,
        String runtimeModeId,
        String artifactType,
        String artifactStatus,
        String gateVerdict,
        String sourceAgent,
        String targetRef,
        String actor,
        Boolean hasWarnings,
        String projectId,
        String workspaceId,
        Boolean hasRollback,
        String q,
        Integer limit,
        String cursor
) {
    public int safeLimit() {
        return Math.max(1, Math.min(limit == null ? 100 : limit, 200));
    }
}
