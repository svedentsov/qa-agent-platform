package com.svedentsov.qa.assistant.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Agent selected for a turn, including an immutable snapshot of attached skills. */
public record AssistantAgentInvocation(
        String id,
        String name,
        String description,
        String prompt,
        String modelName,
        List<AssistantSkillInvocation> skills,
        List<String> skillIds,
        Boolean custom
) {
    public AssistantAgentInvocation {
        skills = immutableNullableList(skills);
        skillIds = immutableNullableList(skillIds);
    }

    public AssistantAgentInvocation(
            String id,
            String name,
            String description,
            String prompt,
            String modelName,
            List<AssistantSkillInvocation> skills,
            Boolean custom
    ) {
        this(id, name, description, prompt, modelName, skills, List.of(), custom);
    }

    public AssistantAgentInvocation withResolvedSkills(List<AssistantSkillInvocation> resolvedSkills) {
        return new AssistantAgentInvocation(id, name, description, prompt, modelName, resolvedSkills, skillIds, custom);
    }

    public boolean isCustomAgent() {
        return Boolean.TRUE.equals(custom) || (prompt != null && !prompt.isBlank());
    }

    private static <T> List<T> immutableNullableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
