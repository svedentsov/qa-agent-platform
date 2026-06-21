package com.svedentsov.qa.agent.builder.api.dto;

import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillRunSnapshotResponse;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record CustomAgentTestResponse(
        String answer,
        String renderedPrompt,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        long durationMs,
        String modelName,
        OffsetDateTime createdAt,
        List<SkillInvocationDto> skillsUsed,
        UUID runId,
        List<SkillRunSnapshotResponse> skillRunSnapshots
) {
    public CustomAgentTestResponse(
            String answer,
            String renderedPrompt,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            long durationMs,
            String modelName,
            OffsetDateTime createdAt,
            List<SkillInvocationDto> skillsUsed
    ) {
        this(answer, renderedPrompt, promptTokens, completionTokens, totalTokens, durationMs, modelName, createdAt, skillsUsed, null, List.of());
    }
}
