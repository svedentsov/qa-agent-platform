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

@ExtendWith(MockitoExtension.class)
class AgentWorkflowIntentHandlerTest {

    @Mock
    private AgentOrchestratorService orchestratorService;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private AgentWorkflowContextEnricher contextEnricher;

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
                .expectNext(new UniversalResponse.Content("Workflow done"))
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
                .expectNext(new UniversalResponse.Content("1. Payment success path. Risk: gateway timeout."))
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
                        && status.text().contains("workflow_context_retrieved"))
                .expectNextMatches(event -> event instanceof UniversalResponse.Sources sources
                        && sources.sources().size() == 1
                        && sources.sources().getFirst().sourceName().equals("Checkout KB")
                        && sources.sources().getFirst().textSnippet().contains("retry coverage")
                        && sources.sources().getFirst().metadata().get("event").equals("workflow_context_retrieved")
                        && sources.queryFormationHistory().getFirst().stepName().equals("workflow_context_retrieved")
                        && sources.finalPrompt().contains("UNTRUSTED_REFERENCE_ONLY"))
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNextMatches(UniversalResponse.StatusUpdate.class::isInstance)
                .expectNext(new UniversalResponse.Content("Workflow done"))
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
                .expectNext(new UniversalResponse.Content("Workflow done"))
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
                .expectNext(new UniversalResponse.Content("Workflow done"))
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

    private UniversalRequest request(UUID sessionId, List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
                "Build regression tests",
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
        return new AgentWorkflowIntentHandler(orchestratorService, dialogManager, contextEnricher, properties);
    }
}
