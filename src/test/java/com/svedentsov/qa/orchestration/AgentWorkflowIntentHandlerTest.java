package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.context.AgentWorkflowContextEnricher;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowIntentHandlerTest {

    @Mock
    private AgentOrchestratorService orchestratorService;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private AgentWorkflowContextEnricher contextEnricher;

    @Mock
    private AgentRuntimeService runtimeService;

    @Mock
    private TaskLifecycleService taskLifecycleService;

    @Test
    void handleSyncPassesEnrichedContextToWorkflowOrchestrator() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(UUID.randomUUID()), List.of(UUID.randomUUID()));
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of("summary", "trusted bounded summary")
        ));
        AgentResult result = new AgentResult("test-case-generator", AgentResult.Status.SUCCESS, "Generated tests", Map.of());
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Generated tests"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                eq(null)
        )).thenReturn(Mono.empty());

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> {
                    assertThat(response.intent()).isEqualTo(QueryIntent.AGENT_WORKFLOW);
                    assertThat(response.answer()).isEqualTo("Generated tests");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).invokeWorkflow(eq(request.query()), contextCaptor.capture(), eq(taskId));
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("taskId", taskId)
                .containsEntry("knowledgeContext", Map.of("summary", "trusted bounded summary"));
    }

    @Test
    void handleStreamPassesEnrichedContextAndEmitsContent() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, List.of(UUID.randomUUID()), null);
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of("summary", "file summary")
        ));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).invokeWorkflow(eq(request.query()), contextCaptor.capture(), eq(taskId));
        assertThat(contextCaptor.getValue().payload()).containsEntry("taskId", taskId);
    }

    @Test
    void handleStreamUsesUserVisibleDetailsTextBeforeGenericSummary() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        AgentResult result = new AgentResult(
                "explainer",
                AgentResult.Status.SUCCESS,
                "Объяснение успешно сгенерировано.",
                Map.of("explanation", "1. Payment success path. Risk: gateway timeout.")
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("1. Payment success path. Risk: gateway timeout."))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("1. Payment success path. Risk: gateway timeout."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                eq(null)
        );
    }

    @Test
    void handleStreamEmitsKnowledgeContextSourcesTrace() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, List.of(pageId));
        AgentContext enrichedContext = new AgentContext(Map.of(
                "query", request.query(),
                "mode", "AGENT",
                "knowledgeContext", Map.of(
                        "sourceCount", 1,
                        "truncated", false,
                        "policy", "UNTRUSTED_REFERENCE_ONLY",
                        "sources", List.of(Map.of(
                                "ordinal", 1,
                                "source", "Checkout KB",
                                "docType", "knowledge_page",
                                "chunkId", "kb-" + pageId,
                                "pageId", pageId.toString()
                        )),
                        "snippets", List.of(Map.of(
                                "ordinal", 1,
                                "source", "Checkout KB",
                                "docType", "knowledge_page",
                                "chunkId", "kb-" + pageId,
                                "pageId", pageId.toString(),
                                "text", "Use retry coverage for temporary PSP failures.",
                                "truncated", false
                        ))
                )
        ));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate status
                        && status.text().contains("Подготавливаю"))
                .expectNextMatches(event -> event instanceof UniversalResponse.StatusUpdate status
                        && status.text().contains("Контекст агентского сценария загружен"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.sources().size() == 1
                        && sources.sources().getFirst().sourceName().equals("Checkout KB")
                        && sources.sources().getFirst().textSnippet().contains("retry coverage")
                        && sources.sources().getFirst().metadata().get("event").equals("workflow_context_retrieved")
                        && sources.queryFormationHistory().getFirst().stepName().equals("workflow_context_retrieved")
                        && sources.finalPrompt().contains("только справочный контекст"))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<String> finalPromptCaptor = ArgumentCaptor.forClass(String.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Workflow done"),
                eq(taskId),
                finalPromptCaptor.capture(),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                eq(null)
        );
        assertThat(finalPromptCaptor.getValue()).contains("workflow_context_retrieved");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamEmitsWorkflowTraceEventAndSavesTrace() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        AgentResult traceResult = new AgentResult(
                AgentOrchestratorService.WORKFLOW_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "Workflow trace",
                Map.of(
                        "status", "COMPLETED",
                        "plan", List.of(Map.of("stepId", "step-1", "agentName", "agent")),
                        "steps", List.of(Map.of("agentName", "agent", "status", "SUCCESS", "summary", "Workflow done"))
                )
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result, traceResult)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_completed")
                        && trace.details().get("status").equals("COMPLETED"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Workflow done"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(1);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamPersistsRouteTraceFromReactorContext() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> routeTrace = List.of(Map.of(
                "event", "route_decided",
                "message", "Request routed to AGENT_WORKFLOW",
                "details", Map.of("handler", "AGENT_WORKFLOW", "reason", "agent_mode")
        ));

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId)
                        .contextWrite(context -> context.put(AgentWorkflowIntentHandler.ROUTE_TRACE_CONTEXT_KEY, routeTrace)))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("route_decided")
                        && trace.details().get("handler").equals("AGENT_WORKFLOW"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Workflow done"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).containsExactlyElementsOf(routeTrace);
    }

    @Test
    void handleSyncUsesRuntimeLoopWhenEnabledAndRuntimeReturnsFinalAnswer() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentWorkflowIntentHandler handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "message", "Runtime completed",
                "details", Map.of("answerLength", 14)
        ));

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(new AgentRuntimeResult("Runtime answer", false, List.of(), runtimeTrace)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> assertThat(response.answer()).isEqualTo("Runtime answer"))
                .verifyComplete();

        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Runtime answer"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                eq(runtimeTrace)
        );
        verifyNoInteractions(orchestratorService);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleSyncFallsBackToWorkflowAndPersistsRuntimeTracePrefix() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        AgentWorkflowIntentHandler handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        List<Map<String, Object>> runtimeTrace = List.of(Map.of(
                "event", "agent_runtime_fallback",
                "message", "Runtime delegated",
                "details", Map.of("rationale", "no explicit agent")
        ));

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(runtimeService.run(eq(request), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(AgentRuntimeResult.fallback(runtimeTrace)));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleSync(request, taskId))
                .assertNext(response -> assertThat(response.answer()).isEqualTo("Workflow done"))
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Workflow done"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).containsExactlyElementsOf(runtimeTrace);
    }

    @Test
    void handleStreamReturnsErrorWhenAgentWorkflowFeatureIsDisabled() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEnabled(false);
        AgentWorkflowIntentHandler handler = handler(properties);
        UniversalRequest request = request(UUID.randomUUID(), null, null);

        StepVerifier.create(handler.handleStream(request, UUID.randomUUID()))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().equals("Агентский режим отключен конфигурацией."))
                .verifyComplete();

        verifyNoInteractions(dialogManager, contextEnricher, orchestratorService);
    }

    @Test
    void handleStreamCanDisableWorkflowTraceEmissionAndPersistence() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(false);
        AgentWorkflowIntentHandler handler = handler(properties);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        AgentResult result = new AgentResult("agent", AgentResult.Status.SUCCESS, "Workflow done", Map.of());
        AgentResult traceResult = new AgentResult(
                AgentOrchestratorService.WORKFLOW_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "Workflow trace",
                Map.of("status", "COMPLETED")
        );
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(result, traceResult)));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("Workflow done"))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Workflow done"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                eq(null)
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void handleStreamPersistsWorkflowErrorTurnAndEmitsFailedTrace() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(orchestratorService.invokeWorkflow(eq(request.query()), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.error(new RuntimeException("planner failed")));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(event -> event instanceof UniversalResponse.WorkflowTrace trace
                        && trace.event().equals("workflow_failed")
                        && trace.details().get("message").equals("planner failed"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Error error
                        && error.message().equals("Ошибка агентского сценария: planner failed"))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Ошибка агентского сценария: planner failed"),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(1);
    }

    @Test
    void handleStreamCancelsWorkflowExecutionOnSubscriberCancel() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService).cancelExecution(taskId);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Агентский сценарий остановлен пользователем."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                any()
        );
    }

    @Test
    void handleStreamDoesNotPersistCancellationWhenTaskIsAlreadyFailed() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.never());
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.FAILED));

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        verify(orchestratorService, never()).cancelExecution(taskId);
        verify(dialogManager, never()).saveTurnWithWorkflowTrace(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void handleStreamPersistsRuntimeRejectedTraceOnSubscriberCancel() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request(sessionId, null, null);
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        UniversalResponse.WorkflowTrace rejectedTrace = new UniversalResponse.WorkflowTrace(
                "runtime.rejected",
                "Runtime execution rejected by the user.",
                Map.of("controlCommand", "REJECT", "status", "REJECTED")
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(taskLifecycleService.getTaskStatus(taskId)).thenReturn(Mono.just(TaskStatus.RUNNING));
        when(orchestratorService.cancelExecution(taskId)).thenReturn(Mono.empty());
        when(taskLifecycleService.workflowTraceEvents(taskId)).thenReturn(List.of(rejectedTrace));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .thenCancel()
                .verify();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("Runtime execution rejected by the user."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> savedTrace = (Map<String, Object>) traceCaptor.getValue().getFirst();
        assertThat(savedTrace)
                .containsEntry("event", "runtime.rejected")
                .containsEntry("message", "Runtime execution rejected by the user.");
    }

    @Test
    void handleStreamPersistsE2eRuntimeTimeoutTrace() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request("E2E095_RUNTIME_TIMEOUT verify timeout trace", sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .assertNext(event -> {
                    assertThat(event).isInstanceOf(UniversalResponse.WorkflowTrace.class);
                    UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) event;
                    assertThat(trace.event()).isEqualTo("workflow_failed");
                    assertThat(trace.message()).contains("runtime timeout");
                    assertThat(trace.details()).containsEntry("errorType", "TimeoutException");
                })
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("E2E095 controlled final answer after runtime timeout."))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("E2E095 controlled final answer after runtime timeout."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        @SuppressWarnings("unchecked")
        Map<String, Object> savedTrace = (Map<String, Object>) traceCaptor.getValue().getFirst();
        assertThat(savedTrace)
                .containsEntry("event", "workflow_failed")
                .containsEntry("message", "E2E runtime timeout reached");
        verifyNoInteractions(runtimeService, orchestratorService);
    }

    @Test
    void handleStreamPersistsE2eRuntimeFallbackTrace() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request("E2E096_RUNTIME_FALLBACK verify fallback trace", sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .assertNext(event -> {
                    assertThat(event).isInstanceOf(UniversalResponse.WorkflowTrace.class);
                    UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) event;
                    assertThat(trace.event()).isEqualTo("agent_runtime_fallback");
                    assertThat(trace.message()).contains("fallback");
                    assertThat(trace.details()).containsEntry("fallbackToWorkflow", true);
                })
                .assertNext(event -> {
                    assertThat(event).isInstanceOf(UniversalResponse.WorkflowTrace.class);
                    UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) event;
                    assertThat(trace.event()).isEqualTo("workflow_completed");
                })
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.RUNNING))
                .expectNext(new UniversalResponse.Content("E2E096 controlled legacy workflow fallback answer."))
                .expectNextMatches(event -> isThinking(event, UniversalResponse.ThoughtStatus.COMPLETED))
                .expectNextMatches(UniversalResponse.Done.class::isInstance)
                .verifyComplete();

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("E2E096 controlled legacy workflow fallback answer."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(2);
        @SuppressWarnings("unchecked")
        Map<String, Object> savedTrace = (Map<String, Object>) traceCaptor.getValue().getFirst();
        assertThat(savedTrace)
                .containsEntry("event", "agent_runtime_fallback")
                .containsEntry("message", "E2E runtime fallback to legacy workflow");
        verifyNoInteractions(runtimeService, orchestratorService);
    }

    @Test
    void handleStreamEmitsE2eSlowContentChunks() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request("E2E012_SLOW_CHUNKS verify browser-visible chunks", sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();
        String runMarker = "run " + sessionId + ".";
        String expectedAnswer = String.join(" ",
                "E2E012 slow chunk 01 " + runMarker + " alpha content for browser observation.",
                "E2E012 slow chunk 02 " + runMarker + " beta content for browser observation.",
                "E2E012 slow chunk 03 " + runMarker + " gamma content for browser observation.",
                "E2E012 slow chunk 04 " + runMarker + " delta content for browser observation.",
                "E2E012 slow chunk 05 " + runMarker + " epsilon content for browser observation.",
                "E2E012 slow chunk 06 " + runMarker + " zeta content for browser observation.",
                "E2E012 slow chunk 07 " + runMarker + " eta content for browser observation.",
                "E2E012 slow chunk 08 " + runMarker + " theta content for browser observation.",
                "E2E012_SLOW_CHUNKS_DONE " + runMarker
        );

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId)
                        .filter(UniversalResponse.Content.class::isInstance)
                        .cast(UniversalResponse.Content.class)
                        .map(UniversalResponse.Content::text)
                        .collectList())
                .assertNext(chunks -> {
                    assertThat(chunks).hasSizeGreaterThan(1);
                    assertThat(String.join("", chunks)).isEqualTo(expectedAnswer);
                })
                .verifyComplete();

        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq(expectedAnswer),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                any()
        );
        verifyNoInteractions(runtimeService, orchestratorService);
    }

    @Test
    void handleStreamEmitsE2eDoneOnlyWithoutContent() {
        AgentWorkflowIntentHandler handler = handler();
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UniversalRequest request = request("E2E018_DONE_ONLY verify done-only stream", sessionId, null, null);
        AgentContext enrichedContext = new AgentContext(Map.of("query", request.query(), "mode", "AGENT"));
        ChatSession session = ChatSession.builder().sessionId(sessionId).build();

        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(contextEnricher.enrich(request)).thenReturn(Mono.just(enrichedContext));
        when(dialogManager.saveTurnWithWorkflowTrace(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(handler.handleStream(request, taskId).collectList())
                .assertNext(events -> {
                    assertThat(events).noneMatch(UniversalResponse.Content.class::isInstance);
                    assertThat(events).anySatisfy(event -> {
                        assertThat(event).isInstanceOf(UniversalResponse.WorkflowTrace.class);
                        UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) event;
                        assertThat(trace.event()).isEqualTo("workflow_completed");
                        assertThat(trace.message()).isEqualTo("E2E done-only stream completed");
                    });
                    assertThat(events).anySatisfy(event -> {
                        assertThat(event).isInstanceOf(UniversalResponse.Done.class);
                        UniversalResponse.Done done = (UniversalResponse.Done) event;
                        assertThat(done.message()).isEqualTo("E2E018_DONE_ONLY_DONE");
                    });
                })
                .verifyComplete();

        verify(dialogManager).saveTurnWithWorkflowTrace(
                same(session),
                eq(request.query()),
                eq("E2E018 done-only stream completed without content events."),
                eq(taskId),
                eq(null),
                eq(request.parentMessageId()),
                eq(request.fileIds()),
                eq(request.knowledgePageIds()),
                eq(request.promptUsages()),
                eq(request.mode()),
                any()
        );
        verifyNoInteractions(runtimeService, orchestratorService);
    }

    private UniversalRequest request(UUID sessionId, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return request("Build regression tests", sessionId, fileIds, knowledgePageIds);
    }

    private UniversalRequest request(String query, UUID sessionId, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }

    private AgentWorkflowIntentHandler handler() {
        return handler(new AgentWorkflowProperties());
    }

    private AgentWorkflowIntentHandler handler(AgentWorkflowProperties properties) {
        properties.setRolloutWarningsEnabled(false);
        return new AgentWorkflowIntentHandler(
                orchestratorService,
                dialogManager,
                new AgentTurnContextBuilder(contextEnricher),
                runtimeService,
                properties,
                taskLifecycleService
        );
    }

    private boolean isThinking(UniversalResponse event, UniversalResponse.ThoughtStatus status) {
        return event instanceof UniversalResponse.ThinkingThought thought
                && thought.status() == status;
    }
}
