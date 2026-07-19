package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Map;
import java.util.List;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Learning Candidate Request, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningCandidateRequest(
        AgentLearningCandidateType candidateType,
        String tenantId,
        UUID projectId,
        String workspaceId,
        UUID sessionId,
        UUID sourceProposalId,
        UUID sourceTrajectoryId,
        UUID sourceExecutionId,
        String sourceAgent,
        String targetRef,
        String runtimeModeId,
        String summary,
        String rationale,
        Map<String, Object> patch,
        Map<String, Object> risk,
        UUID evidencePackageId,
        String evidencePackageHash,
        List<UUID> evidenceItemIds
) {

    public AgentLearningCandidateRequest {
        patch = AgentRuntimeImmutableMaps.copyNestedNullableValues(patch);
        risk = AgentRuntimeImmutableMaps.copyNestedNullableValues(risk);
        evidenceItemIds = List.copyOf(evidenceItemIds == null ? List.of() : evidenceItemIds);
    }

    public AgentLearningCandidateRequest(
            AgentLearningCandidateType candidateType,
            String tenantId,
            UUID projectId,
            String workspaceId,
            UUID sessionId,
            UUID sourceProposalId,
            UUID sourceTrajectoryId,
            UUID sourceExecutionId,
            String sourceAgent,
            String targetRef,
            String runtimeModeId,
            String summary,
            String rationale,
            Map<String, Object> patch,
            Map<String, Object> risk
    ) {
        this(
                candidateType, tenantId, projectId, workspaceId, sessionId,
                sourceProposalId, sourceTrajectoryId, sourceExecutionId, sourceAgent,
                targetRef, runtimeModeId, summary, rationale, patch, risk,
                null, null, List.of()
        );
    }
}
