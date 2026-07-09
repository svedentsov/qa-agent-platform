package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSkillViewExecutorTest {

    private final AgentRuntimeSkillViewExecutor executor = new AgentRuntimeSkillViewExecutor(null);

    @Test
    void executeLoadsInlineSkillWithoutRuntimeServiceAndKeepsTraceRedacted() {
        SkillInvocationDto skill = new SkillInvocationDto(
                "api-e2e",
                "API E2E",
                "Навык для сложных API E2E проверок",
                "# API E2E\nПроверь SECRET_INLINE_SKILL только в planner context.",
                "https://example.local/private-skill",
                "1.0",
                "version-1",
                "hash-123",
                "VALID",
                "INLINE",
                List.of(new SkillInvocationFileDto(
                        "examples/retry.md",
                        "text/markdown",
                        "Файл содержит SECRET_FILE_CONTEXT",
                        34L,
                        "file-hash"
                ))
        );
        AgentInvocationDto owner = new AgentInvocationDto(
                "custom-agent-1",
                "QA Agent",
                "Пользовательский QA агент",
                "Действуй как QA агент",
                "local-model",
                List.of(skill),
                List.of("api-e2e"),
                true
        );

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.skillView("skill:api-e2e", Map.of("target", "skill:api-e2e"), "load skill"),
                        state(owner),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SKILL_VIEW");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("capabilityName", "skill:api-e2e")
                            .containsEntry("ownerAgent", "custom-agent-1")
                            .containsEntry("id", "api-e2e")
                            .containsEntry("name", "API E2E")
                            .containsEntry("contentRedacted", true)
                            .containsEntry("sourceUrlRedacted", true)
                            .containsEntry("fileCount", 1);
                    assertThat(skillFiles(observation)).singleElement()
                            .satisfies(file -> assertThat(file)
                                    .containsEntry("path", "examples/retry.md")
                                    .containsEntry("contentRedacted", true)
                                    .doesNotContainKey("contentText"));
                    assertThat(observation.messageContent())
                            .doesNotContain("SECRET_INLINE_SKILL")
                            .doesNotContain("SECRET_FILE_CONTEXT");
                    assertThat(observation.plannerMessageContent())
                            .contains("SKILL.md")
                            .contains("examples/retry.md")
                            .contains("[скрыто]")
                            .doesNotContain("SECRET_INLINE_SKILL")
                            .doesNotContain("SECRET_FILE_CONTEXT");
                })
                .verifyComplete();
    }

    @Test
    void explicitSkillViewFailureIsTerminalWhenTargetIsUnavailable() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.skillView(
                "skill:missing",
                Map.of(
                        "target", "skill:missing",
                        "terminalAnswer", true,
                        "terminalFailureReason", "EXPLICIT_SKILL_VIEW_FAILURE"
                ),
                "load explicit skill"
        );

        StepVerifier.create(executor.execute(decision, stateWithoutSkill(), UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SKILL_VIEW");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).isEqualTo("Целевой навык недоступен в текущем каталоге.");
                    assertThat(observation.details())
                            .containsEntry("target", "skill:missing")
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("terminalAnswerReason", "EXPLICIT_SKILL_VIEW_FAILURE");
                })
                .verifyComplete();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> skillFiles(AgentRuntimeObservation observation) {
        return (List<Map<String, Object>>) observation.details().get("files");
    }

    private AgentRuntimeState state(AgentInvocationDto owner) {
        UniversalRequest request = new UniversalRequest(
                "skill view",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(owner),
                null,
                InteractionMode.AGENT
        );
        AgentCapability capability = new AgentCapability(
                "skill:api-e2e",
                AgentCapabilityType.SKILL,
                "Навык для API E2E",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of("id", "api-e2e", "name", "API E2E", "ownerAgent", "custom-agent-1"),
                List.of("skill", "custom-agent-skill")
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(),
                List.of(capability)
        );
        return new AgentRuntimeState(request, null, catalog, List.of(), 0);
    }

    private AgentRuntimeState stateWithoutSkill() {
        UniversalRequest request = new UniversalRequest(
                "skill view",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(),
                List.of()
        );
        return new AgentRuntimeState(request, null, catalog, List.of(), 0);
    }
}
