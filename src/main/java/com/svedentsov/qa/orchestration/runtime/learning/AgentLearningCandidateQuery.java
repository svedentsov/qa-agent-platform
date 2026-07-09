package com.svedentsov.qa.orchestration.runtime.learning;

import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Learning Candidate Query, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningCandidateQuery(
        AgentLearningCandidateStatus status,
        AgentLearningCandidateType candidateType,
        String runtimeModeId,
        String targetRef,
        AgentLearningGateVerdict gateVerdict,
        String tenantId,
        UUID projectId,
        String workspaceId,
        UUID sourceTrajectoryId,
        int limit
) {
}
