package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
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

    private UniversalFacade facade(IntentHandler... handlers) {
        return new UniversalFacade(intentRouter, taskOrchestrator, List.of(handlers), dialogManager);
    }

    private UniversalRequest request(String query, InteractionMode mode) {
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
                null,
                null,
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
