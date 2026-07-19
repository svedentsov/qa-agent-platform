package com.svedentsov.qa.orchestration.runtime.planning;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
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
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallAdapter;
import com.svedentsov.qa.orchestration.runtime.provider.UnifiedLlmAgentRuntimePlannerAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
    void forwardsConfiguredOllamaPlannerModel() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        properties.setRuntimePlannerProvider(LlmProvider.OLLAMA);
        properties.setRuntimePlannerModelName("qwen3:30b");
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);

        when(llmClient.callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                any(LlmRequestOptions.class)
        )).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","target":null,"arguments":{"answer":"Configured Ollama planner answered."},"rationale":"configured model"}
                """));

        StepVerifier.create(planner.decide(state(request("Use the configured planner", List.of()), catalog())))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                optionsCaptor.capture()
        );
        assertThat(optionsCaptor.getValue().effectiveProvider()).isEqualTo(LlmProvider.OLLAMA);
        assertThat(optionsCaptor.getValue().modelName()).isEqualTo("qwen3:30b");
        assertThat(optionsCaptor.getValue().json()).isTrue();
        assertThat(optionsCaptor.getValue().applySystemPrompt()).isFalse();
        verify(llmClient, never()).callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE));
    }

    @Test
    void explicitRequestModelOverridesConfiguredOllamaPlannerModel() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        properties.setRuntimePlannerProvider(LlmProvider.OLLAMA);
        properties.setRuntimePlannerModelName("qwen3:30b");
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = requestWithModel(
                "Use the measured seed alias",
                "gpt-oss:20b"
        );

        when(llmClient.callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                any(LlmRequestOptions.class)
        )).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","target":null,"arguments":{"answer":"Measured alias used."},"rationale":"audited request model"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog())))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                optionsCaptor.capture()
        );
        assertThat(optionsCaptor.getValue().effectiveProvider()).isEqualTo(LlmProvider.OLLAMA);
        assertThat(optionsCaptor.getValue().modelName())
                .isEqualTo("gpt-oss:20b");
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
        String rawProviderFailure =
                "500 POST http://localhost:11434/api/chat raw tool arguments={secret-payload}";
        Logger plannerLogger = (Logger) LoggerFactory.getLogger(ModelNativeAgentRuntimePlanner.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        plannerLogger.addAppender(appender);

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.error(new IllegalStateException(rawProviderFailure)));

        try {
            StepVerifier.create(planner.decide(state(request("use session_search query: abc", List.of()), catalog())))
                    .assertNext(decision -> {
                        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                        assertThat(decision.rationale())
                                .contains("Провайдер планировщика модели завершился ошибкой")
                                .doesNotContain("localhost", "secret-payload", "500 POST");
                        assertThat(decision.arguments()).containsEntry("runtimeStatus", "PROVIDER_ERROR");
                        assertThat(decision.arguments()).containsEntry(
                                "answer",
                                "Не удалось получить ответ от модели. Повторите попытку позже."
                        );
                        assertThat(decision.arguments().toString())
                                .doesNotContain("localhost", "secret-payload", "500 POST");
                        assertThat(decision.target()).isNull();
                    })
                    .verifyComplete();
        } finally {
            plannerLogger.detachAppender(appender);
            appender.stop();
        }

        String capturedLogs = appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + "\n" + right);
        assertThat(capturedLogs)
                .contains("errorType=IllegalStateException")
                .doesNotContain(rawProviderFailure, "localhost", "secret-payload", "500 POST");
    }

    @Test
    void expiredAbsoluteDeadlineDoesNotStartProviderTransport() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, enabledProperties());
        AgentRuntimeState state = withDeadline(
                state(request("do not start expired transport", List.of()), catalog()),
                Instant.now().minusSeconds(1)
        );

        StepVerifier.create(planner.decide(state))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeDeadlineExceededException.class);
                    assertThat(((AgentRuntimeDeadlineExceededException) error).stage())
                            .isEqualTo("planner-model");
                })
                .verify();

        verifyNoInteractions(llmClient);
    }

    @Test
    void remainingDeadlineCancelsBlockingProviderAndStaysTypedAsTimeout() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, enabledProperties());
        AtomicBoolean cancelled = new AtomicBoolean();
        AgentRuntimeState state = withDeadline(
                state(request("cancel blocked transport at deadline", List.of()), catalog()),
                Instant.now().plusMillis(75)
        );
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.<UnifiedLlmClient.TokenUsageResponse>never()
                        .doOnCancel(() -> cancelled.set(true)));

        StepVerifier.create(planner.decide(state))
                .expectError(AgentRuntimeDeadlineExceededException.class)
                .verify(Duration.ofSeconds(2));

        assertThat(cancelled).isTrue();
    }

    @Test
    void plannerCallTimeoutStopsBlockedProviderBeforeOverallRuntimeDeadline() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = enabledProperties();
        properties.setRuntimePlannerCallTimeoutSeconds(1);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        AtomicBoolean cancelled = new AtomicBoolean();
        AgentRuntimeState state = withDeadline(
                state(request("do not wait for the overall runtime deadline", List.of()), catalog()),
                Instant.now().plusSeconds(30)
        );
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.<UnifiedLlmClient.TokenUsageResponse>never()
                        .doOnCancel(() -> cancelled.set(true)));

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.arguments()).containsEntry("runtimeStatus", "PROVIDER_ERROR");
                })
                .verifyComplete();

        assertThat(cancelled).isTrue();
    }

    @Test
    void repeatedBlankPlannerResponsesStopBeforeThirdProviderCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, enabledProperties());
        AgentRuntimeObservation blankRepair = new AgentRuntimePlannerRepairException(
                "Planner returned invalid JSON.",
                Map.of("error", "JsonProcessingException [diagnostic=runtime-error-test]")
        ).observation();

        StepVerifier.create(planner.decide(state(
                        request("create several test cases", List.of()),
                        catalog(),
                        List.of(blankRepair, blankRepair),
                        2
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
                    assertThat(decision.arguments()).containsEntry("runtimeStatus", "PROVIDER_ERROR");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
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
        ObjectMapper objectMapper = new ObjectMapper();
        AgentRuntimeModeMetrics metrics = AgentRuntimeModeMetrics.noop();
        return new ModelNativeAgentRuntimePlanner(
                new UnifiedLlmAgentRuntimePlannerAdapter(llmClient, properties, objectMapper, metrics),
                new AgentRuntimeProviderToolCallAdapter(objectMapper),
                objectMapper,
                new JsonExtractorUtil(objectMapper),
                new DefaultAgentRuntimePlanner(),
                properties,
                metrics,
                OrchestrationTelemetry.noop()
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

    private AgentRuntimeState withDeadline(AgentRuntimeState state, Instant deadline) {
        return new AgentRuntimeState(
                state.request(),
                new AgentRuntimeDeadline(deadline).attach(state.context()),
                state.catalog(),
                state.observations(),
                state.iteration()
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

    private UniversalRequest requestWithModel(String query, String modelName) {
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
                List.of(),
                modelName,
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

