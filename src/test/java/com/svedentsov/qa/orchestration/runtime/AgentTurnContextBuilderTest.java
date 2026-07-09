package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRuntimeMemoryBlock;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolution;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSelectionSource;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentTurnContextBuilderTest {

    @Mock
    private AgentWorkflowContextEnricher contextEnricher;

    @Test
    void addsIsolationEnvelopeAndCapabilityProfileToEnrichedContext() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, InteractionMode.AGENT);
        RequestIdentity identity = new RequestIdentity(
                "qa.lead@example.test",
                "user-42",
                List.of("ROLE_QA_LEAD"),
                List.of("AGENT_WORKFLOW_RUN"),
                List.of("project-a", "project-b"),
                List.of("tenant-1")
        );
        AgentContext enriched = AgentContext.builder()
                .sessionId(sessionId)
                .payload(Map.of("query", request.query()))
                .build();

        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enriched));

        AgentTurnContextBuilder builder = new AgentTurnContextBuilder(contextEnricher);

        StepVerifier.create(builder.build(request).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .assertNext(context -> {
                    assertThat(context.sessionId()).isEqualTo(sessionId);
                    assertThat(context.payload()).containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT");
                    assertThat(context.payload()).containsKey(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
                    assertThat(context.payload()).containsKey(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
                    assertThat(context.payload()).containsKey(AgentTurnContextBuilder.PROJECT_INSTRUCTION_BOUNDARY_KEY);
                    assertThat(context.payload()).containsKey(AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY);

                    AgentRuntimeIsolationEnvelope envelope = (AgentRuntimeIsolationEnvelope) context.payload()
                            .get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
                    assertThat(envelope.sessionId()).isEqualTo(sessionId);
                    assertThat(envelope.username()).isEqualTo("qa.lead@example.test");
                    assertThat(envelope.userId()).isEqualTo("user-42");
                    assertThat(envelope.tenantId()).isEqualTo("tenant-1");
                    assertThat(envelope.projectId()).isEqualTo("project-a");
                    assertThat(envelope.authorizedProjectIds()).containsExactly("project-a", "project-b");
                    assertThat(envelope.capabilityProfile()).isEqualTo(CapabilityProfile.AGENT);
                    assertThat(envelope.runtimeModeId()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
                    assertThat(envelope.runtimeModeFingerprint()).startsWith("mode_");
                    assertThat(envelope.runtimeModeSelectedBy())
                            .isEqualTo(AgentRuntimeModeSelectionSource.CAPABILITY_PROFILE.name());
                    AgentRuntimeModeResolution modeResolution = (AgentRuntimeModeResolution) context.payload()
                            .get(AgentTurnContextBuilder.RUNTIME_MODE_RESOLUTION_KEY);
                    assertThat(modeResolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
                    assertThat(modeResolution.fingerprint()).isEqualTo(envelope.runtimeModeFingerprint());
                    AgentRuntimeModeSpec modeSpec = (AgentRuntimeModeSpec) context.payload()
                            .get(AgentTurnContextBuilder.RUNTIME_MODE_KEY);
                    assertThat(modeSpec.id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
                    assertThat(context.payload())
                            .containsEntry(AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY, AgentRuntimeModeRegistry.AGENT_DEFAULT)
                            .containsEntry(AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY, modeResolution.fingerprint());
                    AgentConversationMemorySnapshot snapshot = (AgentConversationMemorySnapshot) context.payload()
                            .get(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY);
                    assertThat(snapshot.messageCount()).isZero();
                    AgentRuntimePromptBoundaryPolicy policy = (AgentRuntimePromptBoundaryPolicy) context.payload()
                            .get(AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY);
                    assertThat(policy.sessionScoped()).isTrue();
                    assertThat(policy.boundaryId()).contains(sessionId.toString(), "AGENT");
                    assertThat(policy.immutablePayloadKeys())
                            .contains(
                                    AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY,
                                    AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY,
                                    AgentTurnContextBuilder.SKILL_INDEX_KEY
                            );
                    assertThat(policy.immutableRuntimeSurfaces()).contains("experienceMemory");
                    AgentExperienceRuntimeMemoryBlock experienceMemory = (AgentExperienceRuntimeMemoryBlock) context.payload()
                            .get(AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY);
                    assertThat(experienceMemory.retrievalEnabled()).isFalse();
                    assertThat(experienceMemory.omitted().toString()).contains("runtime_memory_service_unavailable");
                    assertThat(policy.mutableTurnSurfaces())
                            .contains(
                                    AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY,
                                    "runtimeObservations",
                                    "pendingRuntimeUpdateProposals"
                            );
                    assertThat(policy.reviewOnlyMutationActions())
                            .contains("MEMORY_PROPOSE", "SKILL_UPDATE_PROPOSE");
                    AgentContextReferences contextReferences = (AgentContextReferences) context.payload()
                            .get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
                    assertThat(contextReferences.rawContentIncluded()).isFalse();
                    assertThat(contextReferences.references())
                            .extracting(AgentContextReference::type)
                            .contains(AgentContextReferenceType.SESSION);
                    AgentVerificationEvidence evidence = (AgentVerificationEvidence) context.payload()
                            .get(AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY);
                    assertThat(evidence.status()).isEqualTo(AgentVerificationEvidenceStatus.NOT_RUN);
                    assertThat(evidence.referenceSetHash()).isEqualTo(contextReferences.referenceSetHash());
                    AgentProjectInstructionBoundaryService.ProjectInstructionBoundary instructionBoundary =
                            (AgentProjectInstructionBoundaryService.ProjectInstructionBoundary) context.payload()
                                    .get(AgentTurnContextBuilder.PROJECT_INSTRUCTION_BOUNDARY_KEY);
                    assertThat(instructionBoundary.trustedRoot()).isNotBlank();
                })
                .verifyComplete();
    }

    @Test
    void addsCompactMemorySnapshotFromRequestHistory() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, InteractionMode.AGENT, List.of(
                new MessageDto("USER", "Build a regression checklist"),
                new MessageDto("ASSISTANT", "I will draft it."),
                new MessageDto("USER", "Focus on payments and refunds")
        ));
        AgentContext enriched = AgentContext.builder()
                .sessionId(sessionId)
                .payload(Map.of("query", request.query()))
                .build();

        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enriched));

        AgentTurnContextBuilder builder = new AgentTurnContextBuilder(contextEnricher, new AgentConversationMemoryService());

        StepVerifier.create(builder.build(request))
                .assertNext(context -> {
                    AgentConversationMemorySnapshot snapshot = (AgentConversationMemorySnapshot) context.payload()
                            .get(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY);
                    assertThat(snapshot.messageCount()).isEqualTo(3);
                    assertThat(snapshot.summary()).contains("Build a regression checklist", "Focus on payments and refunds");
                    assertThat(snapshot.openGoals()).contains("Build a regression checklist", "Focus on payments and refunds");
                    assertThat(snapshot.recentMessages()).hasSize(3);
                    assertThat(snapshot.recentMessages())
                            .extracting(AgentRuntimeMessageSummary::type)
                            .containsExactly("user", "assistant", "user");
                    assertThat(snapshot.recentMessages())
                            .extracting(AgentRuntimeMessageSummary::content)
                            .containsExactly(
                                    "Build a regression checklist",
                                    "I will draft it.",
                                    "Focus on payments and refunds"
                            );
                })
                .verifyComplete();
    }

    @Test
    void addsContextCompressionForLongRequestHistory() {
        UUID sessionId = UUID.randomUUID();
        List<MessageDto> history = java.util.stream.IntStream.range(0, 14)
                .mapToObj(index -> new MessageDto(
                        index % 2 == 0 ? "USER" : "ASSISTANT",
                        "Historical message " + index + " with enough detail to be summarized before planner call."
                ))
                .toList();
        UniversalRequest request = request(sessionId, InteractionMode.AGENT, history);
        AgentContext enriched = AgentContext.builder()
                .sessionId(sessionId)
                .payload(Map.of("query", request.query()))
                .build();

        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enriched));

        AgentTurnContextBuilder builder = new AgentTurnContextBuilder(contextEnricher);

        StepVerifier.create(builder.build(request))
                .assertNext(context -> {
                    AgentRuntimeContextCompression compression = (AgentRuntimeContextCompression) context.payload()
                            .get(AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY);
                    assertThat(compression.compressed()).isTrue();
                    assertThat(compression.originalMessageCount()).isEqualTo(14);
                    assertThat(compression.retainedMessageCount()).isEqualTo(8);
                    assertThat(compression.omittedMessageCount()).isEqualTo(6);
                    assertThat(compression.summary()).contains("Historical message 0");
                    assertThat(compression.retainedMessages().toString())
                            .contains("Historical message 13")
                            .doesNotContain("Historical message 0");
                    assertThat(compression.retainedMessages())
                            .extracting(AgentRuntimeMessageSummary::type)
                            .containsOnly("user", "assistant");
                })
                .verifyComplete();
    }

    @Test
    void addsRedactedRuntimeSkillIndexFromCustomAgentMentions() {
        UUID sessionId = UUID.randomUUID();
        SkillInvocationDto inlineSkill = new SkillInvocationDto(
                "skill-inline",
                "API E2E skill",
                "Use for API E2E design",
                "SECRET_SKILL_MD_CONTENT",
                "https://secret.example/skill.md",
                "v1"
        );
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-qa",
                "Custom QA",
                "QA custom agent",
                "SECRET_CUSTOM_AGENT_PROMPT",
                "qa-model",
                List.of(inlineSkill),
                List.of("persisted-skill"),
                true
        );
        UniversalRequest request = request(sessionId, InteractionMode.AGENT, null, List.of(customAgent));
        AgentContext enriched = AgentContext.builder()
                .sessionId(sessionId)
                .payload(Map.of("query", request.query()))
                .build();

        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enriched));

        AgentTurnContextBuilder builder = new AgentTurnContextBuilder(contextEnricher);

        StepVerifier.create(builder.build(request))
                .assertNext(context -> {
                    AgentRuntimeSkillIndex skillIndex = (AgentRuntimeSkillIndex) context.payload()
                            .get(AgentTurnContextBuilder.SKILL_INDEX_KEY);
                    assertThat(skillIndex.skillCount()).isEqualTo(2);
                    assertThat(skillIndex.unresolvedSkillIdCount()).isEqualTo(1);
                    assertThat(skillIndex.contentRedacted()).isTrue();
                    assertThat(skillIndex.toString())
                            .contains("skill-inline", "API E2E skill", "persisted-skill", "custom-qa")
                            .doesNotContain("SECRET_SKILL_MD_CONTENT")
                            .doesNotContain("https://secret.example/skill.md")
                            .doesNotContain("SECRET_CUSTOM_AGENT_PROMPT");
                })
                .verifyComplete();
    }

    private UniversalRequest request(UUID sessionId, InteractionMode mode) {
        return request(sessionId, mode, null);
    }

    private UniversalRequest request(UUID sessionId, InteractionMode mode, List<MessageDto> history) {
        return request(sessionId, mode, history, null);
    }

    private UniversalRequest request(
            UUID sessionId,
            InteractionMode mode,
            List<MessageDto> history,
            List<AgentInvocationDto> agentMentions
    ) {
        return new UniversalRequest(
                "Build regression tests",
                sessionId,
                null,
                null,
                history,
                null,
                null,
                null,
                null,
                null,
                agentMentions,
                null,
                mode
        );
    }
}
