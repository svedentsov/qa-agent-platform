package com.svedentsov.qa.orchestration.dto;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UniversalRequestTest {

    @Test
    void snapshotsListInputsAndExposesImmutableLists() {
        UUID fileId = UUID.randomUUID();
        List<UUID> fileIds = new ArrayList<>(List.of(fileId));
        List<AgentInvocationDto> agentMentions = new ArrayList<>(List.of(agent("custom-reviewer")));

        UniversalRequest request = new UniversalRequest(
                "Проверь релиз",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                fileIds,
                null,
                null,
                agentMentions,
                null,
                InteractionMode.AGENT
        );

        fileIds.add(UUID.randomUUID());
        agentMentions.add(agent("late-reviewer"));

        assertThat(request.fileIds()).containsExactly(fileId);
        assertThat(request.agentMentions())
                .extracting(AgentInvocationDto::id)
                .containsExactly("custom-reviewer");
        assertThatThrownBy(() -> request.fileIds().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> request.agentMentions().add(agent("mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedAgentAndPromptDtoInputs() {
        List<SkillInvocationFileDto> files = new ArrayList<>(List.of(skillFile("guide.md")));
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill-1",
                "Skill",
                null,
                "Use it",
                null,
                "1",
                null,
                null,
                null,
                null,
                files
        );
        List<SkillInvocationDto> skills = new ArrayList<>(List.of(skill));
        List<String> skillIds = new ArrayList<>(List.of("skill-1"));
        AgentInvocationDto agent = new AgentInvocationDto(
                "agent-1",
                "Agent",
                null,
                "Review",
                null,
                skills,
                skillIds,
                true
        );
        List<Object> tags = new ArrayList<>(List.of("fast"));
        Map<String, Object> nestedVariables = new LinkedHashMap<>();
        nestedVariables.put("tags", tags);
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("target", "chat");
        variables.put("metadata", nestedVariables);
        PromptUsageDto usage = new PromptUsageDto(
                UUID.randomUUID(),
                "Helper",
                variables,
                "abc123",
                "insert"
        );

        files.add(skillFile("late.md"));
        skills.add(new SkillInvocationDto("late", "Late", null, "Late", null, "1"));
        skillIds.add("late");
        tags.add("late");
        variables.put("late", true);

        assertThat(skill.filesOrEmpty())
                .extracting(SkillInvocationFileDto::path)
                .containsExactly("guide.md");
        assertThat(agent.skills())
                .extracting(SkillInvocationDto::id)
                .containsExactly("skill-1");
        assertThat(agent.skillIds()).containsExactly("skill-1");
        assertThat(usage.variables()).containsOnlyKeys("target", "metadata");
        assertThat((List<Object>) ((Map<String, Object>) usage.variables().get("metadata")).get("tags"))
                .containsExactly("fast");
        assertThatThrownBy(() -> skill.files().add(skillFile("mutation.md")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> agent.skills().add(skill))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> agent.skillIds().add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> usage.variables().put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<Object>) ((Map<String, Object>) usage.variables().get("metadata")).get("tags")).add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentInvocationDto agent(String id) {
        return new AgentInvocationDto(
                id,
                id,
                null,
                null,
                null,
                List.of(),
                List.of(),
                true
        );
    }

    private SkillInvocationFileDto skillFile(String path) {
        return new SkillInvocationFileDto(path, "text/markdown", "content", 7L, "hash");
    }
}
