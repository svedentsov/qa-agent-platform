package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimePromptAgentMentionViewTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void fromCustomAgentRedactsPromptAndCountsSkills() throws Exception {
        AgentInvocationDto mention = new AgentInvocationDto(
                " custom-agent ",
                " QA архитектор ",
                " Анализирует сложные сценарии ",
                "SECRET_CUSTOM_AGENT_PROMPT",
                " local-model ",
                List.of(new SkillInvocationDto(
                        "skill-inline",
                        "Runtime skill",
                        "Помогает агентскому runtime",
                        "SECRET_SKILL_MD",
                        null,
                        "v1"
                )),
                List.of("persisted-skill"),
                true
        );

        AgentRuntimePromptAgentMentionView view = AgentRuntimePromptAgentMentionView.from(mention);
        Map<String, Object> json = toMap(view);

        assertThat(json)
                .containsEntry("id", "custom-agent")
                .containsEntry("name", "QA архитектор")
                .containsEntry("description", "Анализирует сложные сценарии")
                .containsEntry("modelName", "local-model")
                .containsEntry("custom", true)
                .containsEntry("hasPrompt", true)
                .containsEntry("promptRedacted", true)
                .containsEntry("skillCount", 1)
                .containsEntry("skillIdCount", 1);
        assertThat(json.toString())
                .doesNotContain("SECRET_CUSTOM_AGENT_PROMPT")
                .doesNotContain("SECRET_SKILL_MD");
    }

    @Test
    void fromPlainAgentKeepsFalseAndZeroContractFlags() throws Exception {
        AgentInvocationDto mention = new AgentInvocationDto(
                "plain-agent",
                "Обычный агент",
                " ",
                null,
                null,
                null,
                List.of(),
                false
        );

        Map<String, Object> json = toMap(AgentRuntimePromptAgentMentionView.from(mention));

        assertThat(json)
                .containsEntry("id", "plain-agent")
                .containsEntry("name", "Обычный агент")
                .containsEntry("custom", false)
                .containsEntry("hasPrompt", false)
                .containsEntry("promptRedacted", false)
                .containsEntry("skillCount", 0)
                .containsEntry("skillIdCount", 0)
                .doesNotContainKeys("description", "modelName", "prompt");
    }

    private Map<String, Object> toMap(AgentRuntimePromptAgentMentionView view) throws Exception {
        String json = objectMapper.writeValueAsString(view);
        return objectMapper.readValue(json, new TypeReference<>() {
        });
    }
}
