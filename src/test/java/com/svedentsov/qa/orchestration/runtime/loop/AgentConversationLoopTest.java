package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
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
import static org.mockito.ArgumentMatchers.eq;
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
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "Create a curation ticket");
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
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("Требуется подтверждение перед выполнением curation-action.");
                    assertThat(result.observations()).containsExactly(observation);
                    assertThat(result.trace())
                            .extracting(item -> item.get("event"))
                            .contains("approval_required", "agent_runtime_final_answer");
                })
                .verifyComplete();

        verify(planner, times(1)).decide(any(AgentRuntimeState.class));
        verify(executionEngine, times(1)).execute(decision, state, taskId);
        verifyNoInteractions(llmClient);
    }

    @Test
    void plannerRepairAfterSuccessfulObservationReturnsObservedAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeMaxIterations(2);
        AgentConversationLoop loop = loop(properties);
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "read linked TMS test");
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(
                Map.of("query", "read linked TMS test"),
                "read evidence"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "TMS test case content\nTitle: Admin can obtain a token",
                Map.of("evidenceType", "TMS_TEST_CASE")
        );
        AgentRuntimePlannerRepairException repair = new AgentRuntimePlannerRepairException(
                "Planner returned an invalid final answer after evidence.",
                Map.of("repairCode", "TEST_REPAIR")
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class)))
                .thenReturn(Mono.just(decision))
                .thenReturn(Mono.error(repair));
        when(executionEngine.execute(eq(decision), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("TMS test case content");
                    assertThat(result.finalAnswer()).contains("Admin can obtain a token");
                    assertThat(result.observations()).contains(observation);
                })
                .verifyComplete();
    }

    @Test
    void providerUsageIsRecordedInDecisionBudgetTrace() {
        AgentConversationLoop loop = loop();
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
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).isEqualTo("usage-aware answer");
                    Map<?, ?> decisionDetails = (Map<?, ?>) result.trace().getFirst().get("details");
                    Map<?, ?> budget = (Map<?, ?>) decisionDetails.get("budget");
                    assertThat(budget.get("actualProviderUsageKnown")).isEqualTo(true);
                    assertThat(budget.get("actualPromptTokens")).isEqualTo(1_000L);
                    assertThat(budget.get("actualCompletionTokens")).isEqualTo(250L);
                    assertThat(decisionDetails.get("providerUsage").toString()).contains("runtime-planner");
                })
                .verifyComplete();

        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void replyExactlyPromptUsesPlannerInsteadOfDirectAnswerShortcut() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "reply exactly: LOCAL_ONLY_MARKER");
        List<Map<String, Object>> trace = new ArrayList<>();

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("model-selected answer")));

        StepVerifier.create(loop.run(state, taskId, trace))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("model-selected answer"))
                .verifyComplete();

        verify(planner).decide(any(AgentRuntimeState.class));
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void sessionSearchPromptUsesPlannerAndReturnsControlledAnswerInsteadOfLegacyFallback() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(sessionId, "поиск по сессии query: ABC limit 5");

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.controlledStop("model planner fallback")));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    assertThat(result.finalAnswer()).contains("Агентский режим активен");
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeState> stateCaptor = ArgumentCaptor.forClass(AgentRuntimeState.class);
        verify(planner).decide(stateCaptor.capture());
        assertThat(stateCaptor.getValue().request().query()).contains("поиск по сессии");
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void knowledgeContentQuestionUsesRagBeforeModelPlanner() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        AgentRuntimeState state = stateWithKnowledgeContext(
                sessionId,
                pageId,
                "what marker is in the selected source",
                "[source 1: Agent E2E Knowledge]\nMarker: LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149."
        );

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Marker: LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149.",
                Map.of("terminalAnswer", true, "evidenceType", "RAG_ANSWER")
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer())
                        .isEqualTo("Marker: LIVE_E2E004_KNOWLEDGE_ROUTE_1782578422149."))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        assertThat(decisionCaptor.getValue().type()).isEqualTo(AgentRuntimeDecisionType.CALL_RAG);
        assertThat(decisionCaptor.getValue().arguments())
                .containsEntry("policyOverride", "EXPLICIT_SOURCE_REQUIRES_RAG_BEFORE_MODEL_PLANNING");
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void uploadedFileQuestionUsesRagBeforeModelPlanner() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        AgentRuntimeState state = stateWithUploadedFileContext(
                sessionId,
                fileId,
                "summarize uploaded file marker LOCAL_FILE_MARKER"
        );

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "LOCAL_FILE_MARKER",
                Map.of("terminalAnswer", true, "evidenceType", "RAG_ANSWER")
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("LOCAL_FILE_MARKER"))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        ArgumentCaptor<AgentRuntimeState> stateCaptor = ArgumentCaptor.forClass(AgentRuntimeState.class);
        verify(executionEngine).execute(decisionCaptor.capture(), stateCaptor.capture(), eq(taskId));
        assertThat(decisionCaptor.getValue().type()).isEqualTo(AgentRuntimeDecisionType.CALL_RAG);
        assertThat(stateCaptor.getValue().request().fileIds()).containsExactly(fileId);
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void explicitSlashAgentInvocationUsesCallAgentBeforeModelPlanner() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String rawReport = "Title: Password reset link expires immediately.";
        AgentRuntimeState state = stateWithAgentCatalog(
                sessionId,
                "/bug-report-summarizer {\"arguments\":{\"rawReportText\":\"" + rawReport + "\"}}",
                "bug-report-summarizer"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "bug-report-summarizer",
                AgentRuntimeObservation.Status.SUCCESS,
                "Баг-репорт успешно проанализирован.",
                Map.of(
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS",
                        "agentName", "bug-report-summarizer"
                )
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("Баг-репорт успешно проанализирован."))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        AgentRuntimeDecision executed = decisionCaptor.getValue();
        assertThat(executed.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(executed.target()).isEqualTo("bug-report-summarizer");
        assertThat(executed.arguments())
                .containsEntry("rawReportText", rawReport)
                .containsEntry("explicitAgentCall", true)
                .containsEntry("terminalAnswer", true)
                .containsEntry("policyOverride", "EXPLICIT_AGENT_CALL_BEFORE_MODEL_PLANNING");
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void explicitNaturalLanguageAgentInvocationUsesCallAgentBeforeModelPlanner() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String bugTitle = "Checkout payment returns 500 after card authorization";
        String query = "Вызови агента bug-report-enhancer "
                + "через агентский режим чата. "
                + "Используй только этот payload JSON:\n"
                + "{\"bugReportSummary\":{\"title\":\"" + bugTitle + "\","
                + "\"stepsToReproduce\":[\"Open checkout\",\"Submit payment\"],"
                + "\"expectedBehavior\":\"Order is confirmed\","
                + "\"actualBehavior\":\"API returns HTTP 500\"},"
                + "\"isDuplicate\":true}";
        AgentRuntimeState state = stateWithAgentCatalog(sessionId, query, "bug-report-enhancer");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "bug-report-enhancer",
                AgentRuntimeObservation.Status.SUCCESS,
                "Bug report enhanced.",
                Map.of(
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS",
                        "agentName", "bug-report-enhancer"
                )
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("Bug report enhanced."))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        AgentRuntimeDecision executed = decisionCaptor.getValue();
        assertThat(executed.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(executed.target()).isEqualTo("bug-report-enhancer");
        assertThat(executed.arguments())
                .containsEntry("isDuplicate", true)
                .containsEntry("explicitAgentCall", true)
                .containsEntry("terminalAnswer", true)
                .containsEntry("policyOverride", "EXPLICIT_AGENT_CALL_BEFORE_MODEL_PLANNING");
        Map<?, ?> bugSummary = (Map<?, ?>) executed.arguments().get("bugReportSummary");
        assertThat(bugSummary.get("title")).isEqualTo(bugTitle);
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void testCaseQuestionUsesPlannerInsteadOfDirectAnswer() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = stateWithTestCaseContext(
                sessionId,
                "summarize test case TC-42"
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(planner.decide(any(AgentRuntimeState.class))).thenReturn(Mono.just(AgentRuntimeDecision.finalAnswer("model handled test case")));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("model handled test case"))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeState> stateCaptor = ArgumentCaptor.forClass(AgentRuntimeState.class);
        verify(planner).decide(stateCaptor.capture());
        assertThat(stateCaptor.getValue().context().payload()).containsKey("testCases");
        verifyNoInteractions(executionEngine, llmClient);
    }

    @Test
    void tmsTitleLookupUsesDeterministicCommandBeforeFinalAnswer() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "Верни названия всех тестов связанных с функциональностью оплаты банковской картой"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "DETERMINISTIC_COMMAND",
                AgentRuntimeObservation.Status.SUCCESS,
                "1. Оплата картой - успешная авторизация\n2. Оплата картой - недостаточно средств",
                Map.of(
                        "terminalAnswer", true,
                        "commandStatus", "EXECUTED",
                        "intent", "LIST"
                )
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer())
                        .isEqualTo("1. Оплата картой - успешная авторизация\n2. Оплата картой - недостаточно средств"))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        AgentRuntimeDecision executed = decisionCaptor.getValue();
        assertThat(executed.type()).isEqualTo(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND);
        assertThat(executed.arguments()).containsEntry("intent", "LIST");
        assertThat(executed.arguments()).containsEntry("field", "title");
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void explicitSkillViewFailureTerminatesWithoutModelPlannerRetry() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeState state = state(
                sessionId,
                "Покажи SKILL_VIEW для skill:skill-custom-missing. Верни краткий статус загрузки навыка."
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SKILL_VIEW",
                AgentRuntimeObservation.Status.FAILURE,
                "Целевой навык недоступен в текущем каталоге.",
                Map.of(
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_SKILL_VIEW_FAILURE",
                        "target", "skill:skill-custom-missing"
                )
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer())
                        .isEqualTo("Целевой навык недоступен в текущем каталоге."))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        AgentRuntimeDecision executed = decisionCaptor.getValue();
        assertThat(executed.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_VIEW);
        assertThat(executed.target()).isEqualTo("skill:skill-custom-missing");
        assertThat(executed.arguments())
                .containsEntry("policyOverride", "EXPLICIT_SKILL_VIEW_BEFORE_MODEL_PLANNING")
                .containsEntry("terminalAnswer", true);
        verifyNoInteractions(planner, llmClient);
    }

    @Test
    void explicitStateChangingPromptUsesDeterministicCommandBeforeModelPlanner() {
        AgentConversationLoop loop = loop();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID testCaseId = UUID.fromString("d7a9de9b-1548-4add-8b18-490cc6e3db9f");
        AgentRuntimeState state = state(
                sessionId,
                "В тест-кейсе /tms/" + testCaseId + "/edit измени ожидаемый результат на \"Пользователь видит подтверждение оплаты\"."
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "DETERMINISTIC_COMMAND",
                AgentRuntimeObservation.Status.SUCCESS,
                "Команда выполнена.",
                Map.of(
                        "terminalAnswer", true,
                        "commandStatus", "EXECUTED",
                        "field", "expectedresult",
                        "testCaseId", String.valueOf(testCaseId)
                )
        );

        when(controlInbox.drain(eq(taskId), eq(sessionId))).thenReturn(List.of());
        when(executionEngine.execute(any(AgentRuntimeDecision.class), any(AgentRuntimeState.class), eq(taskId)))
                .thenReturn(Mono.just(observation));

        StepVerifier.create(loop.run(state, taskId, new ArrayList<>()))
                .assertNext(result -> assertThat(result.finalAnswer()).isEqualTo("Команда выполнена."))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        verify(executionEngine).execute(decisionCaptor.capture(), any(AgentRuntimeState.class), eq(taskId));
        AgentRuntimeDecision executed = decisionCaptor.getValue();
        assertThat(executed.type()).isEqualTo(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND);
        assertThat(executed.arguments()).containsEntry("intent", "UPDATE_FIELD");
        assertThat(executed.arguments()).containsEntry("targetId", String.valueOf(testCaseId));
        assertThat(executed.arguments()).containsEntry("field", "expectedresult");
        verifyNoInteractions(planner, llmClient);
    }

    private AgentConversationLoop loop() {
        return loop(new AgentWorkflowProperties());
    }

    private AgentConversationLoop loop(AgentWorkflowProperties properties) {
        return new AgentConversationLoop(
                planner,
                executionEngine,
                llmClient,
                properties,
                controlInbox
        );
    }

    private AgentRuntimeState state(UUID sessionId, String query) {
        UniversalRequest request = request(sessionId, query, List.of());
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), catalog(), List.of(), 0);
    }

    private AgentRuntimeState stateWithBudget(UUID sessionId, AgentRuntimeBudget budget) {
        UniversalRequest request = request(sessionId, "Create a curation ticket", List.of());
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        "query", request.query(),
                        AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget
                )),
                catalog(),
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
        UniversalRequest request = request(sessionId, query, List.of(pageId));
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
        return new AgentRuntimeState(request, new AgentContext(payload), catalog(), List.of(), 0);
    }

    private AgentRuntimeState stateWithUploadedFileContext(UUID sessionId, UUID fileId, String query) {
        UniversalRequest request = requestWithFileIds(sessionId, query, List.of(fileId));
        Map<String, Object> payload = Map.of(
                "query", query,
                "uploadedFiles", List.of(Map.of(
                        "id", fileId.toString(),
                        "name", "notes.txt",
                        "content", "LOCAL_FILE_MARKER"
                ))
        );
        return new AgentRuntimeState(request, new AgentContext(payload), catalog(), List.of(), 0);
    }

    private AgentRuntimeState stateWithTestCaseContext(UUID sessionId, String query) {
        UniversalRequest request = request(sessionId, query, List.of());
        Map<String, Object> payload = Map.of(
                "query", query,
                "testCases", List.of(Map.of(
                        "id", "TC-42",
                        "title", "Regression checkout",
                        "status", "READY"
                ))
        );
        return new AgentRuntimeState(request, new AgentContext(payload), catalog(), List.of(), 0);
    }

    private AgentRuntimeState stateWithAgentCatalog(UUID sessionId, String query, String agentName) {
        UniversalRequest request = requestWithAgentMention(sessionId, query, agentName);
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalogWithAgent(agentName),
                List.of(),
                0
        );
    }

    private UniversalRequest request(UUID sessionId, String query, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                knowledgePageIds,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
    }

    private UniversalRequest requestWithFileIds(UUID sessionId, String query, List<UUID> fileIds) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                fileIds,
                List.of(),
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
    }

    private UniversalRequest requestWithAgentMention(UUID sessionId, String query, String agentName) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                List.of(),
                null,
                List.of(new AgentInvocationDto(
                        agentName,
                        agentName,
                        "System agent " + agentName,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        false
                )),
                null,
                InteractionMode.AGENT
        );
    }

    private AgentCapabilityCatalog catalog() {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(),
                List.of()
        );
    }

    private AgentCapabilityCatalog catalogWithAgent(String agentName) {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(new AgentCapability(
                        agentName,
                        AgentCapabilityType.TOOL_AGENT,
                        "System agent " + agentName,
                        CapabilityProfile.AGENT,
                        true,
                        false,
                        false,
                        CapabilityAvailability.available(),
                        Map.of("source", "test"),
                        List.of("agent")
                )),
                List.of()
        );
    }
}
