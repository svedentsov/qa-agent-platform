package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRetrievedRecord;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRuntimeMemoryBlock;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommandType;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.runtime.loop.AgentConversationLoop;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeServiceTest {

    @Mock
    private AgentCapabilityCatalogService catalogService;

    @Mock
    private AgentRuntimePlanner planner;

    @Mock
    private CapabilityExecutionEngine executionEngine;

    @Mock
    private UnifiedLlmClient llmClient;

    private final AgentRuntimeControlInbox controlInbox = new AgentRuntimeControlInbox();

    @Test
    void returnsFinalAnswerFromExecutedObservationWithTrajectoryTrace() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContextReferences contextReferences = new AgentContextReferences(
                List.of(new AgentContextReference(
                        "ctxref-test",
                        AgentContextReferenceType.SESSION,
                        "tenant:test|project:test|session:test",
                        "session-1",
                        "session:session-1",
                        "hash-session",
                        "version-session",
                        "test",
                        "ALLOWED_REFERENCE_ONLY",
                        Map.of("rawContentIncluded", false)
                )),
                1,
                false,
                "reference-set-hash"
        );
        AgentVerificationEvidence verificationEvidence = new AgentVerificationEvidence(
                "evidence-test",
                AgentVerificationEvidenceStatus.NOT_RUN,
                "agent-turn",
                "session-1",
                "request",
                "reference-set-hash",
                "",
                "",
                List.of("ctxref-test"),
                Instant.now(),
                Instant.now()
        );
        AgentContext context = new AgentContext(Map.of(
                "query", request.query(),
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY, new AgentRuntimePromptBoundaryPolicyService()
                        .build(request, AgentRuntimeIsolationEnvelope.from(request, null)),
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, contextReferences,
                AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY, verificationEvidence
        ));
        UUID taskId = UUID.randomUUID();
        AgentCapabilityCatalog catalog = catalog();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", request.query()), "explicit");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "Runtime done",
                Map.of("status", "SUCCESS")
        );

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog);
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            AgentRuntimeBudget budget = (AgentRuntimeBudget) state.context().payload()
                    .get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
            assertThat(budget).isNotNull();
            assertThat(budget.maxEstimatedTokens()).isEqualTo(properties.getRuntimeMaxEstimatedTokens());
            assertThat(budget.estimatedInputTokens()).isPositive();
            if (state.observations().isEmpty()) {
                return Mono.just(decision);
            }
            return Mono.just(AgentRuntimeDecision.finalAnswer(state.observations().getLast().summary()));
        });
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), any(UUID.class)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(service.run(request, context, taskId))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Runtime done");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.observations().getFirst().messageLike())
                            .containsEntry("role", "tool")
                            .containsEntry("name", "root-cause-analyzer")
                            .containsEntry("content", "Runtime done");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().getFirst().get("details").toString())
                            .contains("promptBoundaryPolicy")
                            .contains("runtimeBudget")
                            .contains("estimatedInputTokens")
                            .contains("runtimeObservations")
                            .contains("agentContextReferences")
                            .contains("referenceCount=1")
                            .contains("agentVerificationEvidence")
                            .contains("status=NOT_RUN")
                            .contains("rawContentIncluded=false")
                            .contains("rawEvidenceIncluded=false")
                            .doesNotContain(request.query());
                })
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void recordsExperienceMemoryTraceWithoutRawMemoryContent() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        UUID recordId = UUID.randomUUID();
        AgentExperienceRuntimeMemoryBlock memoryBlock = new AgentExperienceRuntimeMemoryBlock(
                true,
                List.of(new AgentExperienceRetrievedRecord(
                        recordId,
                        "SECRET_MEMORY_TITLE",
                        "SECRET_MEMORY_SUMMARY",
                        "SECRET_MEMORY_LESSON",
                        0.91d,
                        0.82d,
                        List.of("trajectory:memory"),
                        List.of("same_runtime_mode")
                )),
                180,
                List.of(Map.of("reason", "low_confidence"), Map.of("reason", "scope_mismatch")),
                "SECRET_MEMORY_INSTRUCTION"
        );
        AgentContext context = new AgentContext(Map.of(
                "query", request.query(),
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY, AgentRuntimeModeRegistry.TMS_WORKER,
                AgentTurnContextBuilder.EXPERIENCE_MEMORY_KEY, memoryBlock
        ));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("memory aware answer")));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("memory aware answer");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED,
                                    AgentRuntimeTraceEvent.AGENT_EXPERIENCE_MEMORY_RETRIEVED,
                                    AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION,
                                    AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER
                            );
                    Map<String, Object> memoryDetails = (Map<String, Object>) result.trace().get(1).get("details");
                    assertThat(memoryDetails)
                            .containsEntry("retrievalEnabled", true)
                            .containsEntry("recordCount", 1)
                            .containsEntry("tokenEstimate", 180)
                            .containsEntry("omittedCount", 2)
                            .containsEntry("runtimeModeId", AgentRuntimeModeRegistry.TMS_WORKER);
                    assertThat((List<String>) memoryDetails.get("recordIds")).containsExactly(recordId.toString());
                    assertThat((List<String>) memoryDetails.get("omittedReasons"))
                            .containsExactly("low_confidence", "scope_mismatch");
                    assertThat(result.trace().toString())
                            .doesNotContain("SECRET_MEMORY_TITLE")
                            .doesNotContain("SECRET_MEMORY_SUMMARY")
                            .doesNotContain("SECRET_MEMORY_LESSON")
                            .doesNotContain("SECRET_MEMORY_INSTRUCTION");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void fallsBackBeforePlannerWhenEstimatedTokenBudgetIsExceeded() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxEstimatedTokens(1);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer())
                            .contains("Оценочный токен-бюджет агентского режима превышен")
                            .contains("Сократите запрос");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly("agent_runtime_started", "agent_runtime_final_answer");
                    assertThat(result.trace().getLast().get("details").toString())
                            .contains("tokenBudgetExceeded=true")
                            .contains("estimatedInputTokens")
                            .doesNotContain(request.query());
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine);
    }

    @Test
    void countsOriginalExplicitContextSizeBeforePlannerBudgetCheck() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxEstimatedTokens(64_000);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of(
                "query", request.query(),
                "knowledgeContext", Map.of(
                        "available", true,
                        "truncated", true,
                        "originalContentChars", 336_074L,
                        "snippetChars", 1_800L,
                        "sources", List.of(Map.of(
                                "source", "runtime-budget-overflow-context.txt",
                                "contentChars", 336_074L,
                                "snippetChars", 1_800L,
                                "truncated", true
                        )),
                        "snippets", List.of(Map.of(
                                "source", "runtime-budget-overflow-context.txt",
                                "text", "short visible snippet",
                                "truncated", true
                        ))
                )
        ));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("выбранный контекст");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly("agent_runtime_started", "agent_runtime_final_answer");
                    assertThat(result.trace().getLast().get("details").toString())
                            .contains("tokenBudgetExceeded=true")
                            .contains("estimatedInputTokens")
                            .doesNotContain("short visible snippet");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine);
    }

    @Test
    @SuppressWarnings("unchecked")
    void budgetFallbackTraceIsReturnedAsDeepImmutableSnapshot() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxEstimatedTokens(1);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    List<Map<String, Object>> trace = result.trace();
                    Map<String, Object> startedEvent = trace.getFirst();
                    Map<String, Object> startedDetails = (Map<String, Object>) startedEvent.get("details");
                    Map<String, Object> runtimeBudget = (Map<String, Object>) startedDetails.get("runtimeBudget");
                    Map<String, Object> fallbackEvent = trace.getLast();
                    Map<String, Object> fallbackDetails = (Map<String, Object>) fallbackEvent.get("details");

                    assertThat(trace).hasSize(2);
                    assertThat(runtimeBudget.get("tokenBudgetExceeded")).isEqualTo(true);
                    assertThat(fallbackDetails.get("tokenBudgetExceeded")).isEqualTo(true);

                    assertThatThrownBy(() -> trace.add(Map.of("event", "late")))
                            .isInstanceOf(UnsupportedOperationException.class);
                    assertThatThrownBy(() -> startedEvent.put("event", "late"))
                            .isInstanceOf(UnsupportedOperationException.class);
                    assertThatThrownBy(() -> runtimeBudget.put("late", true))
                            .isInstanceOf(UnsupportedOperationException.class);
                    assertThatThrownBy(() -> fallbackDetails.put("late", true))
                            .isInstanceOf(UnsupportedOperationException.class);
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine);
    }

    @Test
    void recordsConfiguredPricingInRuntimeBudgetTrace() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeCostProvider("test-provider");
        properties.setRuntimeCostCurrency("usd");
        properties.setRuntimeInputCostPer1kTokens(2.0);
        properties.setRuntimeOutputCostPer1kTokens(6.0);
        properties.setRuntimeMaxEstimatedCost(0.50);
        AgentWorkflowProperties.RuntimeModelPricing modelPricing = new AgentWorkflowProperties.RuntimeModelPricing();
        modelPricing.setProvider("model-provider");
        modelPricing.setModelName("priced-runtime-model");
        modelPricing.setCurrency("eur");
        modelPricing.setInputCostPer1kTokens(3.0);
        modelPricing.setOutputCostPer1kTokens(9.0);
        modelPricing.setMaxEstimatedCost(0.25);
        properties.getRuntimeModelPricing().put("qa-priced-model", modelPricing);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = requestWithModel("qa-priced-model");
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("priced answer")));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    Map<?, ?> startDetails = (Map<?, ?>) result.trace().getFirst().get("details");
                    Map<?, ?> runtimeBudget = (Map<?, ?>) startDetails.get("runtimeBudget");
                    assertThat(runtimeBudget.get("costProvider")).isEqualTo("model-provider");
                    assertThat(runtimeBudget.get("costModelName")).isEqualTo("priced-runtime-model");
                    assertThat(runtimeBudget.get("costCurrency")).isEqualTo("EUR");
                    assertThat(runtimeBudget.get("pricingConfigured")).isEqualTo(true);
                    assertThat(runtimeBudget.get("inputCostPer1kTokens")).isEqualTo(3.0);
                    assertThat(runtimeBudget.get("outputCostPer1kTokens")).isEqualTo(9.0);
                    assertThat(runtimeBudget.get("maxEstimatedCost")).isEqualTo(0.25);
                    assertThat(runtimeBudget.get("costAccounting")).isEqualTo("configured_input_side_token_pricing");
                    assertThat((Double) runtimeBudget.get("estimatedInputCost")).isPositive();
                    assertThat((Double) runtimeBudget.get("estimatedTotalCost")).isPositive();
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void returnsControlledAnswerWhenPlannerDelegatesToWorkflow() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.controlledStop("no explicit agent")));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("Агентский режим активен");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .contains("agent_runtime_final_answer");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void returnsControlledFallbackAnswerWhenModelPlannerCannotSelectAction() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeModelPlannerEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(Mono.just(AgentRuntimeDecision.controlledStop("model planner unavailable")));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("Агентский режим активен");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .contains("agent_runtime_final_answer");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void returnsModelPlannedFinalAnswerForSimpleTurn() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeModelPlannerEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("Direct runtime answer")));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Direct runtime answer");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void returnsControlledAnswerBeforeExecutionWhenAgentCallBudgetIsExhausted() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxAgentCalls(0);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(
                AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", request.query()), "explicit")
        ));

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("Лимит вызовов возможностей");
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .contains("agent_runtime_final_answer");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void recordsPlannerRepairObservationAndRetriesDecision() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxIterations(3);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));
        AtomicInteger plannerCalls = new AtomicInteger();

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            if (plannerCalls.getAndIncrement() == 0) {
                return Mono.error(new AgentRuntimePlannerRepairException(
                        "Планировщик выбрал неизвестную возможность: missing-agent",
                        Map.of("target", "missing-agent", "allowedTargets", List.of("root-cause-analyzer"))
                ));
            }
            assertThat(state.observations()).hasSize(1);
            assertThat(state.observations().getFirst().capabilityName()).isEqualTo("RUNTIME_PLANNER_REPAIR");
            assertThat(state.observations().getFirst().messageLike())
                    .containsEntry("role", "tool")
                    .containsEntry("name", "RUNTIME_PLANNER_REPAIR");
            return Mono.just(AgentRuntimeDecision.finalAnswer("Восстановлено после исправления решения планировщика."));
        });

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Восстановлено после исправления решения планировщика.");
                    assertThat(result.observations()).hasSize(1);
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void continuesPlannerRepairRetriesWithinIterationBudget() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxIterations(4);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));
        AtomicInteger plannerCalls = new AtomicInteger();

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            int call = plannerCalls.getAndIncrement();
            if (call < 2) {
                return Mono.error(new AgentRuntimePlannerRepairException(
                        "Planner repair " + call,
                        Map.of("attempt", call)
                ));
            }
            assertThat(state.observations()).hasSize(2);
            assertThat(state.observations())
                    .allMatch(observation -> "RUNTIME_PLANNER_REPAIR".equals(observation.capabilityName()));
            return Mono.just(AgentRuntimeDecision.finalAnswer("Recovered after two planner repairs."));
        });

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Recovered after two planner repairs.");
                    assertThat(result.observations()).hasSize(2);
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_observation",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void consumesSteerCommandAsPlannerOnlyRuntimeObservation() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRuntimeMaxIterations(4);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));
        AgentRuntimeControlCommand command = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STEER,
                null,
                request.sessionId(),
                "qa",
                "focus on regression risks",
                null
        );
        controlInbox.enqueue(command);

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState state = invocation.getArgument(0);
            assertThat(state.observations()).hasSize(1);
            AgentRuntimeObservation observation = state.observations().getFirst();
            assertThat(observation.capabilityName()).isEqualTo("RUNTIME_CONTROL");
            assertThat(observation.messageLike().get("content").toString())
                    .doesNotContain("focus on regression risks");
            assertThat(observation.plannerMessageLike().get("content").toString())
                    .contains("focus on regression risks");
            return Mono.just(AgentRuntimeDecision.finalAnswer("Steer applied."));
        });

        StepVerifier.create(service.run(request, context, UUID.randomUUID()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Steer applied.");
                    assertThat(result.observations()).hasSize(1);
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString()).doesNotContain("focus on regression risks");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine);
    }

    @Test
    void terminalControlCommandStopsRuntimeBeforePlannerDecision() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentRuntimeService service = service(properties);
        UniversalRequest request = request();
        AgentContext context = new AgentContext(Map.of("query", request.query()));
        UUID taskId = UUID.randomUUID();
        controlInbox.enqueue(new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.INTERRUPT,
                taskId,
                null,
                "qa",
                "stop",
                null
        ));

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog());

        StepVerifier.create(service.run(request, context, taskId))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("прерван");
                    assertThat(result.observations()).hasSize(1);
                    assertThat(result.trace()).extracting(event -> event.get("event"))
                            .containsExactly(
                                    "agent_runtime_started",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine);
    }

    private UniversalRequest request() {
        return requestWithModel(null);
    }

    private UniversalRequest requestWithModel(String modelName) {
        return new UniversalRequest(
                "Build regression tests",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                modelName,
                InteractionMode.AGENT
        );
    }

    private AgentCapabilityCatalog catalog() {
        return new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of());
    }

    private AgentRuntimeService service(AgentWorkflowProperties properties) {
        AgentConversationLoop conversationLoop = new AgentConversationLoop(planner, executionEngine, llmClient, properties, controlInbox);
        return new AgentRuntimeService(catalogService, conversationLoop, properties);
    }
}
