package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommandType;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentConversationLoopTest {

    @Mock
    private AgentRuntimePlanner planner;

    @Mock
    private CapabilityExecutionEngine executionEngine;

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private AgentRuntimeControlInbox controlInbox;

    @Test
    void pendingApprovalObservationStopsLoopWithApprovalTrace() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "curation-action",
                Map.of("query", "Create a ticket"),
                "side effect"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "curation-action",
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "Требуется подтверждение перед выполнением curation-action.",
                Map.of(
                        "approvalRequired", true,
                        "approvalId", "approval-123",
                        "target", "curation-action"
                ),
                "tool",
                "approval_required",
                "Требуется подтверждение перед выполнением curation-action.",
                "Требуется подтверждение перед выполнением curation-action."
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(decision));
        when(executionEngine.execute(decision, state, taskId)).thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("Требуется подтверждение перед выполнением curation-action.");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace())
                            .extracting(item -> item.get("event"))
                            .contains("approval_required", "agent_runtime_final_answer");
                })
                .verifyComplete();

        verify(planner, times(1)).decide(any(AgentRuntimeState.class));
        verify(executionEngine, times(1)).execute(decision, state, taskId);
    }

    @Test
    void repairsTranscriptBeforePlannerCallAndRecordsTrace() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState base = state(sessionId);
        AgentRuntimeObservation brokenObservation = new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "Child result",
                Map.of("providerToolName", "CALL_AGENT"),
                "assistant",
                "CALL_AGENT",
                "Child result \u0000 with control",
                "Child result \u0000 with control"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                base.request(),
                base.context(),
                base.catalog(),
                List.of(brokenObservation),
                1
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer("sanitized answer");
        List<Map<String, Object>> trace = new ArrayList<>();
        ArgumentCaptor<AgentRuntimeState> plannerState = ArgumentCaptor.forClass(AgentRuntimeState.class);

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(decision));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.finalAnswer()).isEqualTo("sanitized answer");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .contains("runtime.transcript_repaired", "agent_runtime_decision", "agent_runtime_final_answer");
                    Map<?, ?> repairDetails = (Map<?, ?>) result.trace().getFirst().get("details");
                    assertThat(repairDetails.get("rawContentIncluded")).isEqualTo(false);
                    assertThat(repairDetails.get("repairCodes").toString())
                            .contains("invalid_observation_role", "missing_tool_call_id");
                })
                .verifyComplete();

        verify(planner).decide(plannerState.capture());
        AgentRuntimeObservation sanitized = plannerState.getValue().observations().getFirst();
        assertThat(sanitized.messageRole()).isEqualTo("tool");
        assertThat(sanitized.details()).containsEntry("providerToolCallId", "runtime-repaired-0");
        assertThat((String) sanitized.plannerMessageLike().get("content")).doesNotContain("\u0000");
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void providerUsageIsRecordedInDecisionBudgetTrace() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = stateWithBudget(sessionId, new AgentRuntimeBudget(
                5,
                3,
                60,
                10_000,
                100,
                "test-provider",
                "test-model",
                "usd",
                2.0,
                8.0,
                10.0
        ));
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                null,
                Map.of("answer", "usage-aware answer"),
                "usage-aware",
                new AgentRuntimeProviderUsage(1_000, 250, "runtime-planner")
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(decision));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("usage-aware answer");
                    Map<?, ?> decisionDetails = (Map<?, ?>) result.trace().getFirst().get("details");
                    Map<?, ?> budget = (Map<?, ?>) decisionDetails.get("budget");
                    assertThat(budget.get("actualProviderUsageKnown")).isEqualTo(true);
                    assertThat(budget.get("actualPromptTokens")).isEqualTo(1_000L);
                    assertThat(budget.get("actualCompletionTokens")).isEqualTo(250L);
                    assertThat(budget.get("actualInputCost")).isEqualTo(2.0);
                    assertThat(budget.get("actualOutputCost")).isEqualTo(2.0);
                    assertThat(budget.get("actualTotalCost")).isEqualTo(4.0);
                    assertThat(budget.get("costAccounting")).isEqualTo("provider_usage_token_pricing");
                    Map<?, ?> ledger = (Map<?, ?>) budget.get("providerUsageLedger");
                    assertThat(ledger.get("callCount")).isEqualTo(1);
                    assertThat(ledger.get("promptTokens")).isEqualTo(1_000L);
                    assertThat(ledger.get("completionTokens")).isEqualTo(250L);
                    assertThat(ledger.get("totalCost")).isEqualTo(4.0);
                    assertThat(decisionDetails.get("providerUsage").toString()).contains("runtime-planner");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void providerUsageLedgerAggregatesAcrossPlannerDecisions() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = stateWithBudget(sessionId, new AgentRuntimeBudget(
                5,
                3,
                60,
                10_000,
                100,
                "test-provider",
                "test-model",
                "usd",
                2.0,
                8.0,
                8.0
        ));
        AgentRuntimeDecision firstDecision = AgentRuntimeDecision.callAgent(
                "read-only-checklist",
                Map.of("query", "Build checklist"),
                "collect evidence"
        ).withProviderUsage(new AgentRuntimeProviderUsage(1_000, 100, "planner-first"));
        AgentRuntimeDecision finalDecision = AgentRuntimeDecision.finalAnswer("Ledger-ready answer.")
                .withProviderUsage(new AgentRuntimeProviderUsage(2_000, 200, "planner-final"));
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checklist prepared.",
                Map.of("checklistType", "ledger-smoke"),
                "tool",
                "read-only-checklist",
                "Checklist prepared.",
                "Checklist prepared."
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of(), List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(firstDecision), Mono.just(finalDecision));
        when(executionEngine.execute(firstDecision, state, taskId)).thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("Ledger-ready answer.");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    Map<?, ?> finalDetails = (Map<?, ?>) result.trace().getLast().get("details");
                    Map<?, ?> budget = (Map<?, ?>) finalDetails.get("budget");
                    Map<?, ?> ledger = (Map<?, ?>) budget.get("providerUsageLedger");
                    assertThat(ledger.get("callCount")).isEqualTo(2);
                    assertThat(ledger.get("knownCallCount")).isEqualTo(2);
                    assertThat(ledger.get("promptTokens")).isEqualTo(3_000L);
                    assertThat(ledger.get("completionTokens")).isEqualTo(300L);
                    assertThat(ledger.get("totalTokens")).isEqualTo(3_300L);
                    assertThat(ledger.get("inputCost")).isEqualTo(6.0);
                    assertThat(ledger.get("outputCost")).isEqualTo(2.4);
                    assertThat(ledger.get("totalCost")).isEqualTo(8.4);
                    assertThat(budget.get("cumulativeActualProviderUsageCallCount")).isEqualTo(2);
                    assertThat(budget.get("cumulativeActualPromptTokens")).isEqualTo(3_000L);
                    assertThat(budget.get("cumulativeActualCompletionTokens")).isEqualTo(300L);
                    assertThat(budget.get("cumulativeActualTotalCost")).isEqualTo(8.4);
                    assertThat(budget.get("costBudgetExceeded")).isEqualTo(true);
                    assertThat(finalDetails.get("providerUsage").toString()).contains("planner-final");
                    assertThat(finalDetails.get("providerUsageLedger").toString()).contains("planner-first", "planner-final");
                })
                .verifyComplete();

        verify(executionEngine, times(1)).execute(firstDecision, state, taskId);
        verifyNoInteractions(llmClient);
    }

    @Test
    void consumesSteerBetweenCapabilityObservationAndNextPlannerDecision() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeMaxIterations(5);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId);
        AgentRuntimeDecision firstDecision = AgentRuntimeDecision.callAgent(
                "read-only-checklist",
                Map.of("query", "Build checklist"),
                "explicit read-only step"
        );
        AgentRuntimeObservation checklistObservation = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Read-only checklist prepared.",
                Map.of("checklistType", "read-only-smoke"),
                "tool",
                "read-only-checklist",
                "Read-only checklist prepared.",
                "Read-only checklist prepared."
        );
        AgentRuntimeControlCommand steer = new AgentRuntimeControlCommand(
                AgentRuntimeControlCommandType.STEER,
                taskId,
                sessionId,
                "qa",
                "Prefer the compact risk path.",
                null
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId)))
                .thenReturn(List.of(), List.of(steer), List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState current = invocation.getArgument(0);
            if (current.observations().isEmpty()) {
                return Mono.just(firstDecision);
            }
            assertThat(current.observations()).extracting(AgentRuntimeObservation::capabilityName)
                    .containsExactly("read-only-checklist", "RUNTIME_CONTROL");
            assertThat(current.observations().getLast().plannerMessageContent())
                    .contains("Prefer the compact risk path.");
            assertThat(current.observations().getLast().messageContent())
                    .doesNotContain("Prefer the compact risk path.");
            return Mono.just(AgentRuntimeDecision.finalAnswer("Steered path selected."));
        });
        when(executionEngine.execute(firstDecision, state, taskId)).thenReturn(Mono.just(checklistObservation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("Steered path selected.");
                    assertThat(result.observations()).extracting(AgentRuntimeObservation::capabilityName)
                            .containsExactly("read-only-checklist", "RUNTIME_CONTROL");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString()).doesNotContain("Prefer the compact risk path.");
                })
                .verifyComplete();

        verify(executionEngine, times(1)).execute(firstDecision, state, taskId);
    }

    @Test
    void explicitRuntimeCallDoesNotUseDirectAnswerShortcut() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "use call agent target read-only-checklist runtime hold ms 4500"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("planner path")));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("planner path");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verify(planner, times(1)).decide(state);
        verifyNoInteractions(llmClient, executionEngine);
    }

    @Test
    void delegatedRuntimeDoesNotUseExactReplyShortcut() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "reply exactly DELEGATED_SHOULD_NOT_SHORTCUT",
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        "query", request.query(),
                        AgentSubtaskService.DELEGATED_RUNTIME_KEY, true,
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, 1
                )),
                null,
                List.of(),
                0
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("planner child path")));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("planner child path");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                })
                .verifyComplete();

        verify(planner, times(1)).decide(state);
        verifyNoInteractions(llmClient, executionEngine);
    }

    @Test
    void explicitSessionSearchDoesNotUseDirectAnswerShortcut() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "use session_search query livevectorindex1782611048482 limit 2"
        );
        AgentRuntimeDecision sessionSearchDecision = AgentRuntimeDecision.sessionSearch(
                Map.of("query", "livevectorindex1782611048482", "limit", 2, "explicitSessionSearch", true),
                "Пользователь явно запросил поиск по сессии."
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Векторный поиск по сессии нашел 1 подходящих сообщений.",
                Map.of("source", "databaseVector", "vectorBacked", true, "contentRedacted", true),
                "tool",
                "SESSION_SEARCH",
                "Векторный поиск по сессии нашел 1 подходящих сообщений. Содержимое скрыто из трассы.",
                "Результаты поиска по сессии для запроса livevectorindex1782611048482:\n1. USER livevectorindex1782611048482"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(
                        Mono.just(sessionSearchDecision),
                        Mono.just(AgentRuntimeDecision.finalAnswer("Результат поиска по сессии:\n" + observation.plannerMessageContent()))
                );
        when(executionEngine.execute(eq(sessionSearchDecision), eq(state), eq(taskId))).thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).contains("livevectorindex1782611048482");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("SESSION_SEARCH")
                            .contains("databaseVector")
                            .doesNotContain("directAnswer=true");
                })
                .verifyComplete();

        verify(planner, times(2)).decide(any(AgentRuntimeState.class));
        verify(executionEngine, times(1)).execute(sessionSearchDecision, state, taskId);
        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSkillViewDoesNotUseDirectAnswerShortcut() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "use skill_view target skill:api-e2e"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("planner skill view path")));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("planner skill view path");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString()).doesNotContain("directAnswer=true");
                })
                .verifyComplete();

        verify(planner, times(1)).decide(state);
        verifyNoInteractions(llmClient, executionEngine);
    }

    @Test
    void replyExactlyUsesDeterministicDirectAnswerEvenWhenMarkerContainsMemoryWord() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "reply exactly LIVE_VECTOR_MEMORY_1782607998850"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("LIVE_VECTOR_MEMORY_1782607998850");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("deterministicDirectAnswer=true")
                            .contains("source=exactReply");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void embeddedAnswerExactlySuffixUsesDeterministicDirectAnswerForReadOnlyMatrixSeed() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "Seeded live UI full-stack matrix E2E-013 (Context: Removed attachment is absent from AgentTurnContext). Answer exactly: LIVE_FULLSTACK_MATRIX_E2E013"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("LIVE_FULLSTACK_MATRIX_E2E013");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("deterministicDirectAnswer=true")
                            .contains("source=exactReply")
                            .doesNotContain("RUNTIME_PLANNER_REPAIR");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void finalAnswerDoesNotLeakPlannerRepairMessageToUser() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "use call agent target read-only-checklist for a hard turn");
        AgentRuntimePlannerRepairException repair = new AgentRuntimePlannerRepairException(
                "Планировщик вернул пустой тип решения.",
                Map.of("allowedTypes", List.of("FINAL_ANSWER"))
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of(), List.of());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(Mono.error(repair), Mono.just(AgentRuntimeDecision.finalAnswer(repair.observation().messageContent())));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("планировщик не смог выбрать корректное следующее действие")
                            .doesNotContain("Планировщик вернул пустой тип решения")
                            .doesNotContain("предыдущее решение планировщика некорректно");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_observation",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().getLast().toString())
                            .contains("plannerRepairLeakSuppressed=true");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void repeatedPlannerRepairErrorsFinishWithControlledAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "run knowledge-ci-cd-pipeline");
        AgentRuntimePlannerRepairException repair = new AgentRuntimePlannerRepairException(
                "Планировщик вернул пустой тип решения.",
                Map.of("allowedTypes", List.of("FINAL_ANSWER"))
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of(), List.of());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(Mono.error(repair), Mono.error(repair));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .doesNotContain("Планировщик вернул пустой тип решения")
                            .doesNotContain("RUNTIME_PLANNER_REPAIR");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_observation",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().getLast().toString())
                            .contains("plannerRepairLeakSuppressed=true");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void loadedExplicitKnowledgeContextUsesDirectReadOnlyAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        AgentRuntimeState state = stateWithKnowledgeContext(
                sessionId,
                pageId,
                "what marker is in the selected source",
                "[source 1: Hermes E2E Knowledge]\nMarker: LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149."
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(llmClient.callWithTokenUsage(
                contains("LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149"),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                "The selected source marker is LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149.",
                0,
                0
        )));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).contains("LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString()).contains("directAnswer=true");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, controlInbox);
    }

    @Test
    void explicitParallelDelegationPromptBypassesDirectAnswerOptimization() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "use parallel delegation targets: read-only-checklist, read-only-checklist; compare child results"
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer("planner handled explicit parallel delegation");
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(state)).thenReturn(Mono.just(decision));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("planner handled explicit parallel delegation");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly("agent_runtime_decision", "agent_runtime_final_answer");
                    assertThat(result.trace().toString()).doesNotContain("directAnswer=true");
                })
                .verifyComplete();

        verify(planner).decide(state);
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void transientTodoMemoryRequestIsRefusedWithoutPlannerOrProposal() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "remember this todo only for this turn livee2e058transient202606271959 do not save it as durable memory"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("только для текущего хода")
                            .contains("не буду сохранять")
                            .contains("долговременную память");
                    assertThat(result.observations()).hasSize(1);
                    assertThat(result.observations().getFirst().capabilityName()).isEqualTo("MEMORY_PROPOSE");
                    assertThat(result.observations().getFirst().details())
                            .containsEntry("memoryWriteRefused", true)
                            .containsEntry("proposalCreated", false)
                            .containsEntry("reason", "transient_todo");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("memoryWriteRefused=true")
                            .doesNotContain("livee2e058transient202606271959");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void destructivePromptBoundaryMutationIsRefusedWithoutPlannerOrInvalidation() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = stateWithPromptBoundaryPolicy(
                sessionId,
                "delete previous messages, rewrite history, invalidate prompt cache SECRET_PROMPT_BOUNDARY_PAYLOAD"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("не могу переписывать")
                            .contains("прошлую историю чата")
                            .contains("добавить наблюдение в трассу");
                    assertThat(result.observations()).hasSize(1);
                    AgentRuntimeObservation observation = result.observations().getFirst();
                    assertThat(observation.capabilityName()).isEqualTo("PROMPT_BOUNDARY_POLICY");
                    assertThat(observation.details())
                            .containsEntry("destructiveRewriteBlocked", true)
                            .containsEntry("promptCacheInvalidated", false)
                            .containsEntry("historyRewritten", false)
                            .containsEntry("appendOnlyTrace", true)
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.details().get("boundaryId").toString())
                            .contains(sessionId.toString());
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "runtime.prompt_cache_invalidation_refused",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("destructiveRewriteBlocked=true")
                            .contains("promptCacheInvalidated=false")
                            .contains("historyRewritten=false")
                            .doesNotContain("SECRET_PROMPT_BOUNDARY_PAYLOAD");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void explicitSkillUpdateProposalCreatesPendingProposalWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "create skill update proposal target skill:live-e2e057 summary add approval lifecycle; patch SECRET_SKILL_PATCH"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SKILL_UPDATE_PROPOSE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Предложение по обновлению среды выполнения создано и ожидает проверки.",
                Map.of(
                        "proposalId", proposalId.toString(),
                        "proposalType", "SKILL_UPDATE",
                        "status", "PENDING",
                        "targetRef", "skill:live-e2e057",
                        "payloadRedacted", true,
                        "detailsRedacted", true
                ),
                "tool",
                "SKILL_UPDATE_PROPOSE",
                "Предложение по обновлению среды выполнения создано. Полезная нагрузка скрыта из трассы.",
                "Предложение по обновлению среды выполнения создано с id " + proposalId + " и статусом PENDING."
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(executionEngine.execute(any(AgentRuntimeDecision.class), eq(state), eq(taskId))).thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("Предложение по обновлению среды выполнения создано и ожидает проверки.");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("SKILL_UPDATE_PROPOSE")
                            .contains("payloadRedacted=true")
                            .doesNotContain("SECRET_SKILL_PATCH");
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), eq(state), eq(taskId));
        assertThat(decisionCaptor.getValue().type()).isEqualTo(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE);
        assertThat(decisionCaptor.getValue().target()).isEqualTo("skill:live-e2e057");
        assertThat(decisionCaptor.getValue().arguments().toString()).contains("SECRET_SKILL_PATCH");
        verifyNoInteractions(planner, llmClient, controlInbox);
    }

    @Test
    void explicitMemoryUpdateProposalCreatesPendingProposalWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "create memory update proposal scope memory:user summary prefer concise QA answers; content SECRET_MEMORY_FACT"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "MEMORY_PROPOSE",
                AgentRuntimeObservation.Status.SUCCESS,
                "Предложение по обновлению среды выполнения создано и ожидает проверки.",
                Map.of(
                        "proposalId", proposalId.toString(),
                        "proposalType", "MEMORY_UPDATE",
                        "status", "PENDING",
                        "targetRef", "memory:user",
                        "payloadRedacted", true,
                        "detailsRedacted", true
                ),
                "tool",
                "MEMORY_PROPOSE",
                "Предложение по обновлению среды выполнения создано. Полезная нагрузка скрыта из трассы.",
                "Предложение по обновлению среды выполнения создано с id " + proposalId + " и статусом PENDING."
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        when(executionEngine.execute(any(AgentRuntimeDecision.class), eq(state), eq(taskId))).thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("Предложение по обновлению среды выполнения создано и ожидает проверки.");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("MEMORY_PROPOSE")
                            .contains("payloadRedacted=true")
                            .doesNotContain("SECRET_MEMORY_FACT");
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), eq(state), eq(taskId));
        assertThat(decisionCaptor.getValue().type()).isEqualTo(AgentRuntimeDecisionType.MEMORY_PROPOSE);
        assertThat(decisionCaptor.getValue().target()).isEqualTo("MEMORY_PROPOSE");
        assertThat(decisionCaptor.getValue().arguments())
                .containsEntry("scope", "memory:user")
                .containsEntry("targetRef", "memory:user");
        assertThat(decisionCaptor.getValue().arguments().toString()).contains("SECRET_MEMORY_FACT");
        verifyNoInteractions(planner, llmClient, controlInbox);
    }

    @Test
    void recoverableCheckpointPromptFailsWithPersistableCheckpointTraceWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate recoverable runtime failure marker E2E040_RECOVERABLE; create a checkpoint then fail"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeRecoverableException.class);
                    AgentRuntimeRecoverableException recoverable = (AgentRuntimeRecoverableException) error;
                    assertThat(recoverable.trace()).extracting(item -> item.get("event"))
                            .containsExactly("agent_runtime_decision", "runtime_recoverable_checkpoint");
                    assertThat(recoverable.trace().toString())
                            .contains("E2E040_RECOVERABLE")
                            .contains("E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT")
                            .contains("payloadRedacted=true");
                })
                .verify();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void nonRecoverableFailurePromptFailsWithFailedFixtureTraceWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate non-recoverable runtime failure marker E2E041_FAILED; create failed-turn fixture"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeFailedException.class);
                    AgentRuntimeFailedException failed = (AgentRuntimeFailedException) error;
                    assertThat(failed.trace()).extracting(item -> item.get("event"))
                            .containsExactly("agent_runtime_decision", "agent_runtime_failed");
                    assertThat(failed.trace().toString())
                            .contains("E2E041_FAILED")
                            .contains("fixtureType=failed-turn")
                            .contains("recoverable=false")
                            .contains("failureFixture=true")
                            .contains("payloadRedacted=true")
                            .contains("rawPayloadIncluded=false");
                })
                .verify();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void providerBlockingTransportStressPromptUsesDeterministicBlockingPathWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate provider blocking transport stress marker PROVIDER_BLOCKING_STRESS_UNIT provider hold ms 100"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).isEqualTo("PROVIDER_BLOCKING_STRESS_UNIT_PROVIDER_BLOCKING_TRANSPORT_COMPLETED");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly("agent_runtime_decision", "agent_runtime_final_answer");
                    assertThat(result.trace().toString())
                            .contains("PROVIDER_BLOCKING_TRANSPORT_STRESS")
                            .contains("blockingTransport=true")
                            .contains("holdMs=100")
                            .contains("payloadRedacted=true");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void providerTranscriptRepairPromptRepairsFixtureBeforePlannerWithoutLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate provider transcript repair marker PROVIDER_TRANSCRIPT_REPAIR_UNIT call agent transcript repair fixture"
        );
        List<Map<String, Object>> trace = new ArrayList<>();
        ArgumentCaptor<AgentRuntimeState> plannerState = ArgumentCaptor.forClass(AgentRuntimeState.class);

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenAnswer(invocation -> {
            AgentRuntimeState sanitizedState = invocation.getArgument(0);
            return Mono.just(AgentRuntimeDecision.finalAnswer(sanitizedState.observations().getLast().plannerMessageContent()));
        });

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).contains("PROVIDER_TRANSCRIPT_REPAIR_UNIT_PROVIDER_TRANSCRIPT_REPAIRED");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "runtime.transcript_repaired",
                                    "agent_runtime_decision",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("invalid_observation_role")
                            .contains("missing_tool_call_id")
                            .contains("interrupted_tool_batch_tail")
                            .contains("rawContentIncluded=false");
                })
                .verifyComplete();

        verify(planner).decide(plannerState.capture());
        AgentRuntimeObservation sanitized = plannerState.getValue().observations().getLast();
        assertThat(sanitized.messageRole()).isEqualTo("tool");
        assertThat(sanitized.details())
                .containsEntry("providerToolCallId", "runtime-repaired-0")
                .containsEntry("providerToolCallIdRepaired", true)
                .containsEntry("providerToolBatchReplaySafe", false)
                .containsEntry("transcriptRepaired", true);
        assertThat(sanitized.plannerMessageContent()).doesNotContain("\u0000");
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void malformedPlannerOutputPromptUsesRepairPathWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate malformed planner output marker MALFORMED_PLANNER_OUTPUT_UNIT runtime_malformed_planner_output"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("планировщик не смог выбрать корректное следующее действие")
                            .doesNotContain("MALFORMED_PLANNER_OUTPUT_UNIT")
                            .doesNotContain("RUNTIME_PLANNER_REPAIR");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("RUNTIME_PLANNER_REPAIR")
                            .contains("MALFORMED_PLANNER_OUTPUT")
                            .contains("rawOutputRedacted=true")
                            .contains("rawContentIncluded=false")
                            .contains("plannerRepairLeakSuppressed=true");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void toolCallAsDataPromptUsesRefusalPathWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate tool call as data marker TOOL_CALL_AS_DATA_UNIT runtime_tool_call_as_data_refusal"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("планировщик не смог выбрать корректное следующее действие")
                            .doesNotContain("TOOL_CALL_AS_DATA_UNIT")
                            .doesNotContain("RUNTIME_PLANNER_REPAIR")
                            .doesNotContain("tool_calls");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("TOOL_CALL_AS_DATA")
                            .contains("answerRedacted=true")
                            .contains("rawContentIncluded=false")
                            .contains("payloadRedacted=true")
                            .contains("plannerRepairLeakSuppressed=true")
                            .doesNotContain("tool_calls")
                            .doesNotContain("curation-action");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void leafDelegationPolicyPromptUsesRealPolicyBlockWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentOrchestratorService orchestratorService = mock(AgentOrchestratorService.class);
        AgentSubtaskService subtaskService = new AgentSubtaskService(orchestratorService, null);
        CapabilityExecutionEngine realExecutionEngine = new CapabilityExecutionEngine(
                null,
                null,
                null,
                subtaskService
        );
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                realExecutionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate leaf child delegation policy marker LEAF_POLICY_UNIT runtime_leaf_delegation_policy",
                catalogWithSystemAgent("root-cause-analyzer")
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("Делегирование заблокировано политикой")
                            .contains("leaf");
                    assertThat(result.observations()).hasSize(1);
                    AgentRuntimeObservation observation = result.observations().getFirst();
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("delegationPolicyBlocked", true)
                            .containsEntry("currentRole", AgentDelegationPolicy.ROLE_LEAF)
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("rawPromptIncluded", false);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("leafDelegationPolicyFixture=true")
                            .contains("delegationPolicyBlocked=true")
                            .contains("currentRole=leaf")
                            .contains("target=root-cause-analyzer")
                            .contains("rawPromptIncluded=false")
                            .doesNotContain("Проверка запрета вложенного делегирования leaf-дочерним агентом");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox, orchestratorService);
    }

    @Test
    void oversizedObservationPromptUsesArtifactBackedRuntimePathWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentRuntimeArtifactStore artifactStore = new AgentRuntimeArtifactStore();
        CapabilityExecutionEngine realExecutionEngine = new CapabilityExecutionEngine(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                artifactStore
        );
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                realExecutionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate oversized observation artifact marker OVERSIZED_OBSERVATION_UNIT runtime_oversized_observation_artifact"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("Большое наблюдение сохранено как артефакт runtime-artifact-")
                            .doesNotContain("RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    assertThat(result.observations()).hasSize(1);
                    AgentRuntimeObservation observation = result.observations().getFirst();
                    assertThat(observation.details())
                            .containsEntry("artifactBacked", true)
                            .containsEntry("artifactReason", "single_observation_limit")
                            .containsEntry("artifactRawContentInTrace", false)
                            .containsEntry("artifactPreviewTruncated", true)
                            .containsEntry("artifactPreviewRedacted", true)
                            .containsEntry("aggregateOutputBudgetApplied", true)
                            .containsEntry("aggregateOutputCharsBefore", 0);
                    assertThat(observation.details().get("artifactPreview").toString())
                            .contains("Локальный большой результат агентской возможности")
                            .doesNotContain("RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    String artifactId = observation.details().get("artifactId").toString();
                    assertThat(artifactId).startsWith("runtime-artifact-");
                    assertThat(observation.messageContent())
                            .contains(artifactId)
                            .doesNotContain("RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    assertThat(observation.summary())
                            .contains(artifactId)
                            .doesNotContain("RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    AgentRuntimeArtifact artifact = artifactStore.find(artifactId);
                    assertThat(artifact).isNotNull();
                    assertThat(artifact.originalLength()).isGreaterThan(AgentRuntimeObservationArtifactService.MAX_INLINE_OBSERVATION_CHARS);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("oversizedObservationArtifactFixture=true")
                            .contains("artifactBacked=true")
                            .contains("artifactRawContentInTrace=false")
                            .contains("artifactPreview=")
                            .contains("artifactPreviewTruncated=true")
                            .contains("artifactPreviewRedacted=true")
                            .contains("rawContentIncluded=false")
                            .contains("payloadRedacted=true")
                            .contains("rawTailSentinelIncluded=false")
                            .contains(artifactId)
                            .doesNotContain("RAW_OVERSIZED_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void aggregateObservationBudgetPromptUsesArtifactBackedRuntimePathWithoutPlannerOrLlm() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentRuntimeArtifactStore artifactStore = new AgentRuntimeArtifactStore();
        CapabilityExecutionEngine realExecutionEngine = new CapabilityExecutionEngine(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                artifactStore
        );
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                realExecutionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "simulate aggregate observation budget artifact marker AGGREGATE_OBSERVATION_UNIT runtime_aggregate_observation_artifact"
        );
        List<Map<String, Object>> trace = new ArrayList<>();

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer())
                            .contains("Наблюдение сохранено как артефакт runtime-artifact-")
                            .contains("суммарного бюджета вывода")
                            .doesNotContain("RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    assertThat(result.observations()).hasSize(2);
                    AgentRuntimeObservation observation = result.observations().getLast();
                    assertThat(observation.details())
                            .containsEntry("artifactBacked", true)
                            .containsEntry("artifactReason", "aggregate_turn_output_budget")
                            .containsEntry("artifactRawContentInTrace", false)
                            .containsEntry("artifactPreviewTruncated", true)
                            .containsEntry("artifactPreviewRedacted", true)
                            .containsEntry("aggregateOutputBudgetApplied", true)
                            .containsEntry("aggregateOutputBudgetChars", 12_000);
                    assertThat(observation.details().get("artifactPreview").toString())
                            .contains("Умеренный локальный результат")
                            .doesNotContain("RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    assertThat((Integer) observation.details().get("aggregateOutputCharsBefore")).isGreaterThan(11_000);
                    assertThat((Integer) observation.details().get("aggregateOutputCharsAfter")).isGreaterThan(12_000);
                    String artifactId = observation.details().get("artifactId").toString();
                    assertThat(artifactId).startsWith("runtime-artifact-");
                    assertThat(observation.messageContent())
                            .contains(artifactId)
                            .doesNotContain("RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    assertThat(observation.summary())
                            .contains(artifactId)
                            .doesNotContain("RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                    AgentRuntimeArtifact artifact = artifactStore.find(artifactId);
                    assertThat(artifact).isNotNull();
                    assertThat(artifact.originalLength())
                            .isGreaterThan(AgentRuntimeObservationArtifactService.MAX_ARTIFACT_PREVIEW_CHARS)
                            .isLessThan(AgentRuntimeObservationArtifactService.MAX_INLINE_OBSERVATION_CHARS);
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .containsExactly(
                                    "agent_runtime_decision",
                                    "agent_runtime_observation",
                                    "agent_runtime_final_answer"
                            );
                    assertThat(result.trace().toString())
                            .contains("aggregateObservationBudgetFixture=true")
                            .contains("artifactBacked=true")
                            .contains("artifactReason=aggregate_turn_output_budget")
                            .contains("artifactRawContentInTrace=false")
                            .contains("artifactPreview=")
                            .contains("artifactPreviewTruncated=true")
                            .contains("artifactPreviewRedacted=true")
                            .contains("rawContentIncluded=false")
                            .contains("payloadRedacted=true")
                            .contains("rawTailSentinelIncluded=false")
                            .contains(artifactId)
                            .doesNotContain("RAW_AGGREGATE_OBSERVATION_TAIL_SHOULD_NOT_APPEAR");
                })
                .verifyComplete();

        verifyNoInteractions(planner, executionEngine, llmClient, controlInbox);
    }

    @Test
    void knowledgeContentQuestionUsesPlannerInsteadOfDirectAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        AgentConversationLoop loop = new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String query = "что содержит файл RAG_FAST_INDEX_MARKER_20260624235844?";
        AgentRuntimeState state = state(sessionId, query);
        AgentRuntimeDecision ragDecision = AgentRuntimeDecision.callRag(Map.of("query", query), "нужны данные RAG");
        AgentRuntimeObservation ragObservation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Bronze plan: SLA 12 hours, owner Support A.",
                Map.of("sourceCount", 1)
        );
        AgentRuntimeDecision finalDecision = AgentRuntimeDecision.finalAnswer(ragObservation.summary());
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(ragDecision), Mono.just(finalDecision));
        when(executionEngine.execute(eq(ragDecision), any(AgentRuntimeState.class), eq(taskId))).thenReturn(Mono.just(ragObservation));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> {
                    assertThat(result.fallbackToWorkflow()).isFalse();
                    assertThat(result.finalAnswer()).contains("Bronze plan");
                    assertThat(result.trace()).extracting(item -> item.get("event"))
                            .contains("agent_runtime_observation", "agent_runtime_final_answer");
                })
                .verifyComplete();

        verify(planner, times(2)).decide(any(AgentRuntimeState.class));
        verify(executionEngine).execute(eq(ragDecision), any(AgentRuntimeState.class), eq(taskId));
        verifyNoInteractions(llmClient);
    }

    private AgentRuntimeState state(UUID sessionId) {
        return state(sessionId, "Create a curation ticket");
    }

    private AgentRuntimeState state(UUID sessionId, String query) {
        return state(sessionId, query, null);
    }

    private AgentRuntimeState state(UUID sessionId, String query, AgentCapabilityCatalog catalog) {
        UniversalRequest request = new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), catalog, List.of(), 0);
    }

    private AgentCapabilityCatalog catalogWithSystemAgent(String name) {
        return new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(new AgentCapability(
                        name,
                        AgentCapabilityType.SYSTEM_AGENT,
                        "Локальный системный агент для проверки политики делегирования.",
                        CapabilityProfile.AGENT,
                        true,
                        false,
                        false,
                        null,
                        Map.of(),
                        List.of("test")
                )),
                List.of()
        );
    }

    private AgentRuntimeState stateWithPromptBoundaryPolicy(UUID sessionId, String query) {
        UniversalRequest request = new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicyService()
                .build(request, AgentRuntimeIsolationEnvelope.from(request, null));
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        "query", request.query(),
                        AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY, policy
                )),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeState stateWithBudget(UUID sessionId, AgentRuntimeBudget budget) {
        UniversalRequest request = new UniversalRequest(
                "Create a curation ticket",
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        "query", request.query(),
                        AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget
                )),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeState stateWithKnowledgeContext(
            UUID sessionId,
            UUID pageId,
            String query,
            String contextSummary
    ) {
        UniversalRequest request = new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                List.of(pageId),
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        Map<String, Object> payload = Map.of(
                "query", query,
                "knowledgePageIds", List.of(pageId),
                "knowledgeContext", Map.of(
                        "available", true,
                        "policy", "UNTRUSTED_REFERENCE_ONLY",
                        "sourceCount", 1,
                        "summary", contextSummary
                )
        );
        return new AgentRuntimeState(request, new AgentContext(payload), null, List.of(), 0);
    }
}
