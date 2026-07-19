package com.svedentsov.qa.agent.builder.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CustomAgentTestRequest(
        @Size(max = 120) String agentId,
        @Size(max = 80) String name,
        @Size(max = 180) String description,
        @Size(max = 20_000) String prompt,
        @Size(max = 600) String guide,
        @NotBlank @Size(max = 2_000) String task,
        @Valid @Size(max = 20) List<CustomAgentTestMessage> history,
        @Valid @Size(max = 20) List<AssistantSkillInvocation> skills,
        @Size(max = 20) List<@Size(max = 120) String> skillIds,
        @Size(max = 120) String modelName
) {
    public CustomAgentTestRequest(
            String name,
            String description,
            String prompt,
            String guide,
            String task,
            List<CustomAgentTestMessage> history,
            List<AssistantSkillInvocation> skills,
            String modelName
    ) {
        this(null, name, description, prompt, guide, task, history, skills, List.of(), modelName);
    }
}
