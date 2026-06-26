package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import com.svedentsov.qa.rag.fast.FastRagEligibilityPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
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
    void agentModeKeepsSlashDirectInvocation() {
        IntentHandler chatHandler = handler(QueryIntent.CHITCHAT);
        IntentHandler agentHandler = handler(QueryIntent.AGENT_WORKFLOW);
        IntentHandler directHandler = handler(QueryIntent.DIRECT_INVOCATION);
        UniversalFacade facade = facade(chatHandler, agentHandler, directHandler);
        UniversalRequest request = request("/test-quality-gate check release", InteractionMode.AGENT);

        when(dialogManager.getHistoryForRequest(request)).thenReturn(Mono.just(List.of()));
        when(taskOrchestrator.executeStream(any(UniversalRequest.class), same(directHandler)))
                .thenReturn(Flux.just(new UniversalResponse.Content("direct")));

        StepVerifier.create(facade.processStream(request))
                .expectNext(new UniversalResponse.Content("direct"))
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
        return new UniversalFacade(
                intentRouter,
                taskOrchestrator,
                List.of(handlers),
                dialogManager,
                new FastRagEligibilityPolicy(true, 240, 4)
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
