package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentFollowUpContextResolver;
import com.svedentsov.qa.rag.fast.FastRagEligibilityPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UniversalFacadeInteractionModeTest {

    @Mock
    private IntentRouter intentRouter;

    @Mock
    private TaskOrchestrator taskOrchestrator;

    @Mock
    private DialogManager dialogManager;

    @Test
    void chatModeUsesChatHandlerWithoutRouterInference() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facade(chatHandler, agentHandler, directHandler);
        UniversalRequest request = request("Explain flaky tests", InteractionMode.CHAT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(chatHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("chat")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("chat"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeUsesWorkflowHandlerForPlainText() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facade(chatHandler, agentHandler, directHandler);
        UniversalRequest request = request("Build a regression plan", InteractionMode.AGENT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeRoutesSlashInvocationThroughWorkflow() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facade(chatHandler, agentHandler, directHandler);
        UniversalRequest request = request("/test-quality-gate check release", InteractionMode.AGENT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void chatModeKeepsSlashDirectInvocation() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facade(chatHandler, directHandler);
        UniversalRequest request = request("/accessibility-auditor analyze html", InteractionMode.CHAT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(directHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("direct")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("direct"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void chatModeWithKnowledgePagesUsesRagHandlerWithoutRouterInference() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Summarize attached knowledge",
                InteractionMode.CHAT,
                null,
                List.of(UUID.randomUUID())
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void chatModeWithIndexedFactLookupUsesRagHandlerWithoutRouterInference() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        UniversalFacade facade = facade(chatHandler, ragHandler);
        UniversalRequest request = request("What SLA and owner does the Gold plan have?", InteractionMode.CHAT);

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void chatModeWithControlledNoAnswerLookupUsesRagHandlerWithoutRouterInference() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        UniversalFacade facade = facade(chatHandler, ragHandler);
        UniversalRequest request = request("What pending token is configured?", InteractionMode.CHAT);

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void chatModePlainQuestionWithoutFactIntentStaysChat() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        UniversalFacade facade = facade(chatHandler, ragHandler);
        UniversalRequest request = request("How are you?", InteractionMode.CHAT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(chatHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("chat")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("chat"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWithKnowledgePagesUsesRagHandler() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Build a test strategy from attached knowledge",
                InteractionMode.AGENT,
                null,
                List.of(UUID.randomUUID())
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithKnowledgePagesUsesWorkflowWhenAgentFirstRouteEnabled() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Build a test strategy from attached knowledge",
                InteractionMode.AGENT,
                null,
                List.of(UUID.randomUUID())
        );

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWithKnowledgePagesUsesRagHandlerForFactQuestion() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "What SLA and owner does the attached policy have?",
                InteractionMode.AGENT,
                null,
                List.of(UUID.randomUUID())
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithFilesUsesRagHandler() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Analyze attached requirements",
                InteractionMode.AGENT,
                List.of(UUID.randomUUID()),
                null
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithFilesUsesWorkflowWhenAgentFirstRouteEnabled() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Analyze attached requirements",
                InteractionMode.AGENT,
                List.of(UUID.randomUUID()),
                null
        );

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWithEmptySelectedFileUsesRagHandlerForControlledNoAnswer() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Summarize the selected empty file.",
                InteractionMode.AGENT,
                List.of(UUID.randomUUID()),
                null
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithFilesUsesRagHandlerForFactQuestion() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "What owner is configured in the attached file?",
                InteractionMode.AGENT,
                List.of(UUID.randomUUID()),
                null
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeResolvesFollowUpFileContextBeforeRouting() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        AgentFollowUpContextResolver followUpContextResolver = mock(AgentFollowUpContextResolver.class);
        UniversalFacade facade = facadeWithResolver(followUpContextResolver, chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "Выведи содержимое qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt",
                InteractionMode.AGENT
        );
        UUID fileId = UUID.randomUUID();
        UniversalRequest resolvedRequest = withFileIds(request, List.of(fileId));

        when(followUpContextResolver.resolve(request)).thenReturn(Mono.just(resolvedRequest));
        when(taskOrchestrator.executeStream(same(resolvedRequest), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithIndexedFactLookupUsesRagHandlerWithoutAttachment() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request("What MET-003 token is indexed?", InteractionMode.AGENT);

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithIndexedFactLookupUsesWorkflowWhenAgentFirstRouteEnabled() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request("What MET-003 token is indexed?", InteractionMode.AGENT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWithCustomAgentMentionUsesWorkflowWhenAgentFirstRouteEnabled() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(chatHandler, agentHandler);
        UniversalRequest request = requestWithAgentMentions(
                "Ask selected custom reviewer",
                InteractionMode.AGENT,
                List.of(customAgentMention())
        );

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWithSlashCustomAgentMentionUsesWorkflowWhenAgentFirstRouteEnabled() {
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facadeWithAgentFirstRoute(agentHandler, directHandler);
        UniversalRequest request = requestWithAgentMentions(
                "/Custom Reviewer use selected instructions",
                InteractionMode.AGENT,
                List.of(customAgentMention())
        );

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("agent")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("agent"))
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void agentModeWorkflowRouteTraceIsPassedThroughReactorContext() {
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(agentHandler);
        UniversalRequest request = request("Build a regression plan", InteractionMode.AGENT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(agentHandler)))
                .thenReturn(Flux.deferContextual(contextView -> {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> trace = contextView.get(AgentWorkflowIntentHandler.ROUTE_TRACE_CONTEXT_KEY);
                    Map<String, Object> event = trace.get(0);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> details = (Map<String, Object>) event.get("details");
                    return Flux.just(new UniversalResponse.WorkflowTrace(
                            (String) event.get("event"),
                            (String) event.get("message"),
                            details
                    ));
                }));

        StepVerifier.create(facade.processStream(request))
                .assertNext(response -> {
                    assertThat(response).isInstanceOf(UniversalResponse.WorkflowTrace.class);
                    UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) response;
                    assertThat(trace.event()).isEqualTo("route_decided");
                    assertThat(trace.message()).isEqualTo("Запрос направлен в агентский сценарий");
                    assertThat(trace.details())
                            .containsEntry("mode", "AGENT")
                            .containsEntry("handler", "AGENT_WORKFLOW")
                            .containsEntry("reason", "agent_mode")
                            .containsEntry("routeAgentModeFirst", true)
                            .containsEntry("directInvocation", false)
                            .containsEntry("customAgentMentions", 0L);
                })
                .verifyComplete();

        verifyNoInteractions(intentRouter);
    }

    @Test
    void chatModeWithCustomAgentMentionKeepsChatHandler() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facadeWithAgentFirstRoute(chatHandler, agentHandler);
        UniversalRequest request = requestWithAgentMentions(
                "Ask selected custom reviewer",
                InteractionMode.CHAT,
                List.of(customAgentMention())
        );

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(chatHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("chat")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("chat"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithExactIdentifierSourceLookupUsesRagHandlerWithoutAttachment() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request("На каких страницах встречается информация UNSELECTED-065?", InteractionMode.AGENT);

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithExactIdentifierSourceLookupAndModelOverrideUsesRagHandlerWithoutAttachment() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request(
                "На каких страницах встречается информация UNSELECTED-065?",
                InteractionMode.AGENT,
                null,
                null,
                "llama3.1:8b"
        );

        when(taskOrchestrator.executeStream(
                argThat(routedRequest -> "llama3.1:8b".equals(routedRequest.modelName())),
                same(ragHandler)
        )).thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    @Test
    void agentModeWithControlledNoAnswerLookupUsesRagHandlerWithoutAttachment() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler ragHandler = handler(QueryIntent.RAG_QUERY);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        UniversalFacade facade = facade(chatHandler, ragHandler, agentHandler);
        UniversalRequest request = request("What pending token is configured?", InteractionMode.AGENT);

        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(ragHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("rag")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("rag"))
                .verifyComplete();

        verifyNoInteractions(intentRouter, dialogManager);
    }

    private UniversalFacade facade(IntentHandler... handlers) {
        return facade(new AgentWorkflowProperties(), handlers);
    }

    private UniversalFacade facadeWithAgentFirstRoute(IntentHandler... handlers) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRouteAgentModeFirst(true);
        return facade(properties, handlers);
    }

    private UniversalFacade facade(AgentWorkflowProperties properties, IntentHandler... handlers) {
        return new UniversalFacade(
                intentRouter,
                taskOrchestrator,
                List.of(handlers),
                dialogManager,
                new FastRagEligibilityPolicy(true, 240, 2048, 4),
                properties,
                null
        );
    }

    private UniversalFacade facadeWithResolver(AgentFollowUpContextResolver followUpContextResolver, IntentHandler... handlers) {
        return new UniversalFacade(
                intentRouter,
                taskOrchestrator,
                List.of(handlers),
                dialogManager,
                new FastRagEligibilityPolicy(true, 240, 2048, 4),
                new AgentWorkflowProperties(),
                followUpContextResolver
        );
    }

    private UniversalRequest withFileIds(UniversalRequest request, List<UUID> fileIds) {
        return new UniversalRequest(
                request.query(),
                request.sessionId(),
                request.parentMessageId(),
                request.context(),
                request.history(),
                request.ragOptions(),
                request.openApiSource(),
                fileIds,
                request.knowledgePageIds(),
                request.promptUsages(),
                request.agentMentions(),
                request.modelName(),
                request.mode()
        );
    }

    private UniversalRequest request(String query, InteractionMode mode) {
        return request(query, mode, null, null);
    }

    private UniversalRequest request(
            String query,
            InteractionMode mode,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds
    ) {
        return request(query, mode, fileIds, knowledgePageIds, null);
    }

    private UniversalRequest request(
            String query,
            InteractionMode mode,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            String modelName
    ) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null,
                modelName,
                mode
        );
    }

    private UniversalRequest requestWithAgentMentions(
            String query,
            InteractionMode mode,
            List<com.svedentsov.qa.orchestration.dto.AgentInvocationDto> agentMentions
    ) {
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
                agentMentions,
                null,
                mode
        );
    }

    private com.svedentsov.qa.orchestration.dto.AgentInvocationDto customAgentMention() {
        return new com.svedentsov.qa.orchestration.dto.AgentInvocationDto(
                "custom-reviewer",
                "Custom Reviewer",
                "Reviews selected context",
                "Review carefully.",
                null,
                List.of(),
                List.of(),
                true
        );
    }

    private IntentHandler handler(QueryIntent intent) {
        return new IntentHandler() {
            @Override
            public QueryIntent canHandle() {
                return intent;
            }

            @Override
            public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
                return Mono.empty();
            }

            @Override
            public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
                return Flux.empty();
            }
        };
    }
}
