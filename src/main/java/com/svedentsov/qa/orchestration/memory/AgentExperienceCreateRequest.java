package com.svedentsov.qa.orchestration.memory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Experience Create Request, передаваемый внутри контура памяти опыта агентов.
 */
public record AgentExperienceCreateRequest(
        ExperienceType type,
        ExperienceStatus status,
        String title,
        String summary,
        String lesson,
        List<String> applicability,
        List<String> constraints,
        String tenantId,
        String projectId,
        String repository,
        String domain,
        List<String> agentIds,
        List<String> runtimeModes,
        boolean globalScope,
        UUID sourceTrajectoryId,
        UUID sourceTaskId,
        UUID sourceSessionId,
        List<String> artifactRefs,
        List<String> codeRefs,
        List<String> testRefs,
        String redactedExcerpt,
        List<String> tags,
        Map<String, Object> metadata,
        Instant observedAt,
        Instant expiresAt
) {
    public AgentExperienceCreateRequest {
        applicability = List.copyOf(applicability == null ? List.of() : applicability);
        constraints = List.copyOf(constraints == null ? List.of() : constraints);
        agentIds = List.copyOf(agentIds == null ? List.of() : agentIds);
        runtimeModes = List.copyOf(runtimeModes == null ? List.of() : runtimeModes);
        artifactRefs = List.copyOf(artifactRefs == null ? List.of() : artifactRefs);
        codeRefs = List.copyOf(codeRefs == null ? List.of() : codeRefs);
        testRefs = List.copyOf(testRefs == null ? List.of() : testRefs);
        tags = List.copyOf(tags == null ? List.of() : tags);
        metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
    }
}
