package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ModelNativeAgentRuntimePlannerTest {

    @Test
    void returnsControlledStopWhenModelPlannerIsDisabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(false);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);

        StepVerifier.create(planner.decide(state(request("call root-cause-analyzer", List.of()), catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.rationale()).contains("отключен");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void parsesModelJsonDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("Build regression tests", List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"best match"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments()).containsEntry("query", "Find RCA");
                    assertThat(decision.providerUsage()).isNotNull();
                    assertThat(decision.providerUsage().promptTokens()).isEqualTo(11);
                })
                .verifyComplete();
    }

    @Test
    void slashMentionStillUsesModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("/root-cause-analyzer investigate payment failure", List.of(new AgentInvocationDto(
                "root-cause-analyzer",
                "Root cause analyzer",
                null,
                null,
                null,
                null,
                false
        )));

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"investigate payment failure"},"rationale":"model selected explicit mention"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT))
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue()).contains("root-cause-analyzer");
    }

    @Test
    void plannerTransportErrorReturnsControlledStop() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.error(new IllegalStateException("provider unavailable")));

        StepVerifier.create(planner.decide(state(request("use session_search query: abc", List.of()), catalog())))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.rationale()).contains("Планировщик модели");
                    assertThat(decision.target()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void repairsAlreadySelectedFinalAnswerWithoutDeterministicActionSelection() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "Коротко объясни, что делает платформа QA Agent Platform. Ответь одним предложением.",
                List.of()
        );
        AgentRuntimeObservation repair = new AgentRuntimePlannerRepairException(
                "Final answer is missing answer text.",
                AgentRuntimePlannerDecisionRepairDetails.finalAnswerMissing(Map.of()).toMap()
        ).observation();

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","target":null,"arguments":{"answer":"QA Agent Platform помогает организовать AI-поддержанное тестирование, анализ качества и работу QA-агентов в одном рабочем контуре."},"rationale":"repaired missing answer"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")), List.of(repair), 3)))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("QA Agent Platform")
                            .contains("тестирование");
                })
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue())
                .contains("repairing an already selected FINAL_ANSWER")
                .contains("Do not select a new capability, agent, pipeline")
                .contains("\"query\":\"Коротко объясни, что делает платформа QA Agent Platform. Ответь одним предложением.\"");
    }

    @Test
    void doesNotUseFinalAnswerRepairPromptWhenContextEvidenceIsMissing() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = "What is the content of test http://localhost:8080/tms/114830ce-6bb5-43db-811a-01d9cc0c4db0/edit ?";
        AgentRuntimeObservation earlierFinalAnswerRepair = new AgentRuntimePlannerRepairException(
                "Final answer is missing answer text.",
                AgentRuntimePlannerDecisionRepairDetails.finalAnswerMissing(Map.of()).toMap()
        ).observation();
        AgentRuntimeObservation repair = new AgentRuntimePlannerRepairException(
                "Final answer is missing required source evidence.",
                Map.of(
                        "decisionType", "FINAL_ANSWER",
                        "repairCode", "FINAL_ANSWER_MISSING_CONTEXT_EVIDENCE",
                        "answerIssue", "MISSING_CONTEXT_EVIDENCE",
                        "contextReferenceTypes", List.of("TMS_TEST_CASE")
                )
        ).observation();

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_RAG","target":"CALL_RAG","arguments":{"query":"What is the content of test http://localhost:8080/tms/114830ce-6bb5-43db-811a-01d9cc0c4db0/edit ?"},"rationale":"read referenced source"}
                """));

        StepVerifier.create(planner.decide(state(request(query, List.of()), catalog(), List.of(earlierFinalAnswerRepair, repair), 2)))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_RAG);
                    assertThat(decision.arguments()).containsEntry("query", query);
                })
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue())
                .doesNotContain("repairing an already selected FINAL_ANSWER")
                .contains("contextReferences")
                .contains("referenced source")
                .contains("CALL_RAG");
    }

    @Test
    void malformedPlannerJsonReturnsRepairSignal() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(tokenUsage("not json"));

        StepVerifier.create(planner.decide(state(request("Build regression tests", List.of()), catalog())))
                .expectError(AgentRuntimePlannerRepairException.class)
                .verify();
    }

    private ModelNativeAgentRuntimePlanner planner(UnifiedLlmClient llmClient, AgentWorkflowProperties properties) {
        return new ModelNativeAgentRuntimePlanner(
                llmClient,
                new ObjectMapper(),
                new JsonExtractorUtil(new ObjectMapper()),
                new DefaultAgentRuntimePlanner(),
                properties
        );
    }

    private AgentWorkflowProperties enabledProperties() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        return properties;
    }

    private Mono<UnifiedLlmClient.TokenUsageResponse> tokenUsage(String text) {
        return Mono.just(new UnifiedLlmClient.TokenUsageResponse(text, 11, 7));
    }

    private AgentRuntimeState state(UniversalRequest request, AgentCapabilityCatalog catalog) {
        return state(request, catalog, List.of(), 0);
    }

    private AgentRuntimeState state(
            UniversalRequest request,
            AgentCapabilityCatalog catalog,
            List<AgentRuntimeObservation> observations,
            int iteration
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", request.query());
        AgentContext context = new AgentContext(request.sessionId(), "", payload);
        payload.put(
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY,
                new AgentContextReferenceResolver().resolve(request, context, null)
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(request.sessionId(), "", payload),
                catalog,
                observations,
                iteration
        );
    }

    private UniversalRequest request(String query, List<AgentInvocationDto> mentions) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                mentions,
                null,
                InteractionMode.AGENT
        );
    }

    private AgentCapabilityCatalog catalog(AgentCapability... capabilities) {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(capabilities),
                List.of()
        );
    }

    private AgentCapability agent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }
}

