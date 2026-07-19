package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestResponse;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCustomAgentResponseDetailsTest {

    @Test
    void exportsSafeCustomAgentResponseDetailsWithoutRenderedPrompt() {
        UUID runId = UUID.randomUUID();
        AgentInvocationDto mention = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review test cases",
                "Hidden prompt",
                "qa-model",
                List.of(),
                List.of(),
                true
        );
        AssistantSkillInvocation skill = new AssistantSkillInvocation(
                "skill-1",
                "Risk Review",
                "Find risk",
                "SECRET_SKILL_MD",
                null,
                "v1",
                "version-1",
                "hash-1",
                "VALID",
                "LOCAL",
                List.of()
        );
        CustomAgentTestResponse response = new CustomAgentTestResponse(
                "Reviewed",
                "SECRET_RENDERED_PROMPT",
                10,
                5,
                15,
                42,
                "qa-model",
                OffsetDateTime.now(),
                List.of(skill),
                runId,
                List.of()
        );

        Map<String, Object> details = AgentRuntimeCustomAgentResponseDetails.from(mention, response).toMap();

        assertThat(details)
                .containsEntry("customAgentId", "custom-qa")
                .containsEntry("customAgentName", "QA Reviewer")
                .containsEntry("modelName", "qa-model")
                .containsEntry("runId", runId.toString())
                .containsEntry("promptTokens", 10L)
                .containsEntry("completionTokens", 5L)
                .containsEntry("totalTokens", 15L)
                .containsEntry("durationMs", 42L)
                .containsEntry("skillRunSnapshotCount", 0)
                .doesNotContainKeys("renderedPrompt", "prompt");
        assertThat(details.toString()).doesNotContain("SECRET_RENDERED_PROMPT", "SECRET_SKILL_MD");

        List<?> skillsUsed = (List<?>) details.get("skillsUsed");
        assertThat(skillsUsed).hasSize(1);
        Map<?, ?> exportedSkill = (Map<?, ?>) skillsUsed.getFirst();
        assertThat(exportedSkill.get("id")).isEqualTo("skill-1");
        assertThat(exportedSkill.get("name")).isEqualTo("Risk Review");
        assertThat(exportedSkill.get("version")).isEqualTo("v1");
        assertThat(exportedSkill.get("versionId")).isEqualTo("version-1");
        assertThat(exportedSkill.get("contentHash")).isEqualTo("hash-1");
        assertThat(exportedSkill.get("validationStatus")).isEqualTo("VALID");
        assertThat(exportedSkill.get("sourceType")).isEqualTo("LOCAL");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableList(skillsUsed).add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(exportedSkill).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsCustomAgentAndSkillSnapshotBeforeExportingDetails() {
        UUID runId = UUID.randomUUID();
        AgentInvocationDto mention = new AgentInvocationDto(
                "custom TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "QA TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "Review test cases",
                "Hidden prompt",
                "qa-model",
                List.of(),
                List.of(),
                true
        );
        AssistantSkillInvocation skill = new AssistantSkillInvocation(
                "skill TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "Risk TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "Find risk",
                "SECRET_SKILL_MD",
                null,
                "v1",
                "version TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "hash TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                "VALID",
                "LOCAL",
                List.of()
        );
        CustomAgentTestResponse response = new CustomAgentTestResponse(
                "Reviewed",
                "SECRET_RENDERED_PROMPT",
                10,
                5,
                15,
                42,
                "model TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630",
                OffsetDateTime.now(),
                List.of(skill),
                runId,
                List.of()
        );

        Map<String, Object> details = AgentRuntimeCustomAgentResponseDetails.from(mention, response).toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_CUSTOM_AGENT_DETAILS_20260630", "SECRET_RENDERED_PROMPT", "SECRET_SKILL_MD")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("runId", runId.toString())
                .containsEntry("promptTokens", 10L)
                .containsEntry("completionTokens", 5L)
                .containsEntry("totalTokens", 15L);
    }

    @SuppressWarnings("unchecked")
    private List<Object> mutableList(Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> mutableMap(Object value) {
        return (Map<Object, Object>) value;
    }
}
