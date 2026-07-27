package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskSubmission;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.conversation.ConversationQueryService;
import com.svedentsov.qa.orchestration.runtime.AgentFollowUpContextResolver;
import com.svedentsov.qa.orchestration.runtime.approval.AssistantTurnAuthorizationLeaseRegistry;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.rag.fast.FastRagEligibilityPolicy;
import org.junit.jupiter.api.Test;
import reactor.adapter.JdkFlowAdapter;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Flow;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrchestrationBackgroundAuthorizationTest {

    @Test
    void asyncAssistantTurnDoesNotReachRoutingWithoutAnActiveAccessLease() {
        Fixture fixture = deniedFixture();

        Flow.Publisher<AssistantTaskSubmission> publisher = fixture.service().submit(request(fixture.sessionId()));

        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(publisher))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
        verifyLeaseCapture(fixture);
        verifyNoInteractions(fixture.taskOrchestrator());
    }

    @Test
    void streamingAssistantTurnDoesNotReachRoutingWithoutAnActiveAccessLease() {
        Fixture fixture = deniedFixture();

        Flow.Publisher<AssistantStreamEvent> publisher = fixture.service().stream(request(fixture.sessionId()));

        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(publisher))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
        verifyLeaseCapture(fixture);
        verifyNoInteractions(fixture.taskOrchestrator());
    }

    private Fixture deniedFixture() {
        UUID sessionId = UUID.randomUUID();
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        when(authorization.captureLease(
                eq(IamPermissionCatalog.PLATFORM_USE),
                argThat(scope -> scope != null
                        && scope.identifier().equals("assistant-turn:" + sessionId))))
                .thenReturn(reactor.core.publisher.Mono.error(new StaleBackgroundAuthorizationException()));
        when(authorization.currentLease()).thenReturn(reactor.core.publisher.Mono.empty());
        TaskOrchestrator tasks = mock(TaskOrchestrator.class);
        OrchestrationService service = new OrchestrationService(
                mock(IntentRouter.class),
                tasks,
                List.of(),
                mock(ConversationQueryService.class),
                mock(FastRagEligibilityPolicy.class),
                new AgentWorkflowProperties(),
                new MultilingualDeterministicCommandParser(),
                mock(AgentFollowUpContextResolver.class),
                authorization,
                new AssistantTurnAuthorizationLeaseRegistry());
        return new Fixture(sessionId, service, tasks, authorization);
    }

    private void verifyLeaseCapture(Fixture fixture) {
        verify(fixture.authorization()).captureLease(
                eq(IamPermissionCatalog.PLATFORM_USE),
                argThat(scope -> scope != null
                        && scope.identifier().equals("assistant-turn:" + fixture.sessionId())));
    }

    private AssistantTurnRequest request(UUID sessionId) {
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
                UUID.randomUUID());
    }

    private record Fixture(
            UUID sessionId,
            OrchestrationService service,
            TaskOrchestrator taskOrchestrator,
            BackgroundAuthorizationService authorization
    ) {
    }
}
