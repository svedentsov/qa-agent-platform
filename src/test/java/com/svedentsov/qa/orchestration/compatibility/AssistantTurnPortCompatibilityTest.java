package com.svedentsov.qa.orchestration.compatibility;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskSubmission;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.IntentRouter;
import com.svedentsov.qa.orchestration.OrchestrationService;
import com.svedentsov.qa.orchestration.TaskOrchestrator;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.conversation.ConversationQueryService;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.rag.fast.FastRagEligibilityPolicy;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import org.reactivestreams.Publisher;
import org.junit.jupiter.api.Test;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;
import java.util.List;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
class AssistantTurnPortCompatibilityTest {

    @Test
    void submitKeepsExecutionDeferredUntilTheCallerSubscribes() {
        AtomicBoolean subscribed = new AtomicBoolean();
        UUID taskId = UUID.randomUUID();
        TaskOrchestrator tasks = mock(TaskOrchestrator.class);
        AssistantIntentHandler handler = mock(AssistantIntentHandler.class);
        when(tasks.executeAsync(any(UniversalRequest.class), same(handler))).thenReturn(Mono.defer(() -> {
            subscribed.set(true);
            return Mono.just(new TaskSubmissionResponse(taskId));
        }));
        ServiceFixture fixture = fixture(tasks, handler);

        Flow.Publisher<AssistantTaskSubmission> publisher = fixture.service().submit(request());

        assertThat(subscribed).isFalse();
        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(publisher))
                .expectNext(new AssistantTaskSubmission(taskId))
                .verifyComplete();
        assertThat(subscribed).isTrue();
    }

    @Test
    void streamKeepsExecutionDeferredAndPreservesTheEvent() {
        AtomicBoolean subscribed = new AtomicBoolean();
        TaskOrchestrator tasks = mock(TaskOrchestrator.class);
        AssistantIntentHandler handler = mock(AssistantIntentHandler.class);
        when(tasks.executeStream(any(UniversalRequest.class), same(handler))).thenReturn(Flux.defer(() -> {
            subscribed.set(true);
            return Flux.just(new UniversalResponse.StatusUpdate("running"));
        }));
        ServiceFixture fixture = fixture(tasks, handler);

        Flow.Publisher<AssistantStreamEvent> publisher = fixture.service().stream(request());

        assertThat(subscribed).isFalse();
        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(publisher))
                .expectNext(new AssistantStreamEvent.StatusUpdate("running"))
                .verifyComplete();
        assertThat(subscribed).isTrue();
    }

    @Test
    void streamReusesCompatibleLeaseRegisteredForTheDetachedTurn() {
        UUID sessionId = UUID.randomUUID();
        TaskOrchestrator tasks = mock(TaskOrchestrator.class);
        AssistantIntentHandler handler = mock(AssistantIntentHandler.class);
        when(tasks.executeStream(any(UniversalRequest.class), same(handler)))
                .thenReturn(Flux.just(new UniversalResponse.StatusUpdate("running")));
        ServiceFixture fixture = fixture(tasks, handler);
        AuthorizationResourceScope scope = AuthorizationResourceScope.instance("assistant-turn:" + sessionId);
        when(fixture.lease().requiredPermission()).thenReturn(IamPermissionCatalog.PLATFORM_USE);
        when(fixture.lease().resourceScope()).thenReturn(scope);
        AssistantTurnRequest request = request(sessionId);

        StepVerifier.create(fixture.authorizationLeaseRegistry().withLease(
                        request.clientTurnId(),
                        fixture.lease(),
                        () -> JdkFlowAdapter.flowPublisherToFlux(fixture.service().stream(request))
                ))
                .expectNext(new AssistantStreamEvent.StatusUpdate("running"))
                .verifyComplete();

        verify(fixture.authorization(), never()).captureLease(any(), any());
    }

    private ServiceFixture fixture(TaskOrchestrator tasks, AssistantIntentHandler handler) {
        IntentRouter router = mock(IntentRouter.class);
        ConversationQueryService conversations = mock(ConversationQueryService.class);
        FastRagEligibilityPolicy fastRag = mock(FastRagEligibilityPolicy.class);
        when(handler.intent()).thenReturn(QueryIntent.CHITCHAT);
        when(conversations.getHistoryForRequest(any(UniversalRequest.class)))
                .thenReturn(Mono.just(List.of()));
        when(router.determineIntent(any(UniversalRequest.class)))
                .thenReturn(Mono.just(QueryIntent.CHITCHAT));
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        BackgroundAuthorizationLease lease = mock(BackgroundAuthorizationLease.class);
        AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry =
                new AssistantTurnAuthorizationLeaseRegistry();
        when(authorization.currentLease()).thenReturn(Mono.empty());
        when(authorization.captureLease(any(), any())).thenReturn(Mono.just(lease));
        when(authorization.authorizeSideEffect(same(lease), any())).thenAnswer(invocation -> {
            Supplier<? extends Mono<?>> sideEffect = invocation.getArgument(1);
            return sideEffect.get();
        });
        when(authorization.authorizeStreamingSideEffect(same(lease), any())).thenAnswer(invocation -> {
            Supplier<? extends Publisher<?>> sideEffect = invocation.getArgument(1);
            return Flux.from(sideEffect.get());
        });
        return new ServiceFixture(new OrchestrationService(
                router,
                tasks,
                List.of(handler),
                conversations,
                fastRag,
                new AgentWorkflowProperties(),
                new MultilingualDeterministicCommandParser(),
                null,
                authorization,
                authorizationLeaseRegistry
        ), authorization, lease, authorizationLeaseRegistry);
    }

    private static AssistantTurnRequest request() {
        return request(UUID.randomUUID());
    }

    private static AssistantTurnRequest request(UUID sessionId) {
        return new AssistantTurnRequest(
                "question",
                sessionId,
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
                null,
                UUID.randomUUID()
        );
    }

    private record ServiceFixture(
            OrchestrationService service,
            BackgroundAuthorizationService authorization,
            BackgroundAuthorizationLease lease,
            AssistantTurnAuthorizationLeaseRegistry authorizationLeaseRegistry
    ) {
    }
}
