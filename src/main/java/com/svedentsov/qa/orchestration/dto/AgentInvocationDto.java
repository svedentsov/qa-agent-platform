package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Agent selected in chat input. Custom agents carry their runtime prompt from the builder.")
public record AgentInvocationDto(
        @Schema(description = "Frontend/local custom agent id")
        @Size(max = 120)
        String id,

        @Schema(description = "Agent display name")
        @Size(max = 120)
        String name,

        @Schema(description = "Agent description")
        @Size(max = 500)
        String description,

        @Schema(description = "Custom agent prompt/instructions")
        @Size(max = 20_000)
        String prompt,

        @Schema(description = "Preferred model for this agent")
        @Size(max = 120)
        String modelName,

        @Schema(description = "Skills attached to this custom agent")
        @Valid
        @Size(max = 20)
        List<SkillInvocationDto> skills,

        @Schema(description = "Persisted skill ids selected for this agent")
        @Size(max = 20)
        List<@Size(max = 120) String> skillIds,

        @Schema(description = "True when this mention came from the builder/local custom agent catalog")
        Boolean custom
) {
    public AgentInvocationDto(
            String id,
            String name,
            String description,
            String prompt,
            String modelName,
            List<SkillInvocationDto> skills,
            Boolean custom
    ) {
        this(id, name, description, prompt, modelName, skills, List.of(), custom);
    }

    public AgentInvocationDto withResolvedSkills(List<SkillInvocationDto> resolvedSkills) {
        return new AgentInvocationDto(id, name, description, prompt, modelName, resolvedSkills, skillIds, custom);
    }

    public boolean isCustomAgent() {
        return Boolean.TRUE.equals(custom) || (prompt != null && !prompt.isBlank());
    }
}
