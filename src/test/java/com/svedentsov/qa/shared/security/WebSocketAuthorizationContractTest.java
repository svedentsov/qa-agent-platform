package com.svedentsov.qa.shared.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.consciousness.SystemStateBroadcaster;
import com.svedentsov.qa.consciousness.SystemStateWebSocketHandler;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.ide.ArchitecturalAdherenceService;
import com.svedentsov.qa.ide.SymbioteWebSocketHandler;
import com.svedentsov.qa.tms.agent.domain.entity.AgentActivityLog;
import com.svedentsov.qa.tms.agent.api.websocket.AgentCollaborationWebSocketHandler;
import com.svedentsov.qa.tms.agent.service.AgentActivityService;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebSocketAuthorizationContractTest {

    @Test
    void systemStateStreamUsesLeaseAndClosesWhenItBecomesStale() {
        BackgroundAuthorizationService authorizations = mock(BackgroundAuthorizationService.class);
        BackgroundAuthorizationLease lease = lease("websocket:system-state");
        when(authorizations.captureLease(
                IamPermissionCatalog.PLATFORM_USE,
                AuthorizationResourceScope.instance("websocket:system-state")
        )).thenReturn(Mono.just(lease));
        when(authorizations.authorizeStreamingSideEffect(eq(lease), anySupplier()))
                .thenReturn(Flux.error(new StaleBackgroundAuthorizationException()));

        SystemStateBroadcaster broadcaster = mock(SystemStateBroadcaster.class);
        WebSocketSession session = session(URI.create("wss://app.example.test/api/v1/state-stream"), Flux.empty());
        SystemStateWebSocketHandler handler = new SystemStateWebSocketHandler(
                broadcaster, new ObjectMapper(), authorizations
        );

        StepVerifier.create(handler.handle(session)).verifyComplete();

        verify(session).close(CloseStatus.POLICY_VIOLATION);
        verifyNoInteractions(broadcaster);
    }

    @Test
    void symbioteReauthorizesEveryMessageAndEnforcesBurstRate() {
        BackgroundAuthorizationService authorizations = passThroughAuthorizations("websocket:symbiote");
        ArchitecturalAdherenceService adherenceService = mock(ArchitecturalAdherenceService.class);
        when(adherenceService.analyze(any())).thenReturn(Flux.empty());
        String payload = "{\"codeContent\":\"class A {}\",\"project\":\"p\",\"module\":\"m\",\"layer\":\"api\"}";
        Flux<WebSocketMessage> inbound = Flux.range(0, 21).map(ignored -> message(payload));
        WebSocketSession session = session(
                URI.create("wss://app.example.test/api/v1/symbiote/analyze"), inbound
        );
        SymbioteWebSocketHandler handler = new SymbioteWebSocketHandler(
                adherenceService, new ObjectMapper(), authorizations
        );

        StepVerifier.create(handler.handle(session)).verifyComplete();

        verify(adherenceService, times(20)).analyze(any());
        verify(authorizations, times(21)).authorizeStreamingSideEffect(
                any(BackgroundAuthorizationLease.class), anySupplier()
        );
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void symbioteRejectsOversizedMessageBeforeAnalysis() {
        BackgroundAuthorizationService authorizations = passThroughAuthorizations("websocket:symbiote");
        ArchitecturalAdherenceService adherenceService = mock(ArchitecturalAdherenceService.class);
        WebSocketSession session = session(
                URI.create("wss://app.example.test/api/v1/symbiote/analyze"),
                Flux.just(message("x".repeat(64 * 1024 + 1)))
        );
        SymbioteWebSocketHandler handler = new SymbioteWebSocketHandler(
                adherenceService, new ObjectMapper(), authorizations
        );

        StepVerifier.create(handler.handle(session)).verifyComplete();

        verifyNoInteractions(adherenceService);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void collaborationStreamUsesScopedLeaseAndAuthorizedActivityLifecycle() {
        UUID agentActivityId = UUID.randomUUID();
        BackgroundAuthorizationService authorizations = passThroughAuthorizations(
                "websocket:collaboration:agent"
        );
        AgentCollaborationEventService eventService = mock(AgentCollaborationEventService.class);
        AgentActivityService activityService = mock(AgentActivityService.class);
        when(eventService.subscribeToAgentEvents("reviewer")).thenReturn(Flux.empty());
        when(activityService.startActivity(
                eq("reviewer"), eq(null), eq(null),
                eq(AgentActivityLog.ActivityType.VIEWING), eq(null)
        )).thenReturn(Mono.just(AgentActivityLog.builder().id(agentActivityId).build()));
        when(activityService.endActivity(agentActivityId)).thenReturn(Mono.empty());
        WebSocketSession session = session(
                URI.create("wss://app.example.test/api/v1/testcases/collaboration/ws?agentName=reviewer"),
                Flux.empty()
        );
        AgentCollaborationWebSocketHandler handler = new AgentCollaborationWebSocketHandler(
                eventService, activityService, new ObjectMapper(), authorizations
        );

        StepVerifier.create(handler.handle(session)).verifyComplete();

        verify(authorizations).captureLease(
                IamPermissionCatalog.PLATFORM_USE,
                AuthorizationResourceScope.instance("websocket:collaboration:agent")
        );
        verify(authorizations).authorizeSideEffect(any(BackgroundAuthorizationLease.class), anyMonoSupplier());
        verify(eventService).subscribeToAgentEvents("reviewer");
        verify(activityService).endActivity(agentActivityId);
    }

    @Test
    void collaborationRejectsAmbiguousSelectorBeforeAuthorizationAndSubscription() {
        BackgroundAuthorizationService authorizations = mock(BackgroundAuthorizationService.class);
        AgentCollaborationEventService eventService = mock(AgentCollaborationEventService.class);
        AgentActivityService activityService = mock(AgentActivityService.class);
        WebSocketSession session = session(
                URI.create("wss://app.example.test/api/v1/testcases/collaboration/ws"
                        + "?projectId=" + UUID.randomUUID() + "&agentName=reviewer"),
                Flux.empty()
        );
        AgentCollaborationWebSocketHandler handler = new AgentCollaborationWebSocketHandler(
                eventService, activityService, new ObjectMapper(), authorizations
        );

        StepVerifier.create(handler.handle(session)).verifyComplete();

        verify(session).close(CloseStatus.POLICY_VIOLATION);
        verifyNoInteractions(authorizations, eventService, activityService);
    }

    private BackgroundAuthorizationService passThroughAuthorizations(String coordinate) {
        BackgroundAuthorizationService authorizations = mock(BackgroundAuthorizationService.class);
        BackgroundAuthorizationLease lease = lease(coordinate);
        when(authorizations.captureLease(
                IamPermissionCatalog.PLATFORM_USE,
                AuthorizationResourceScope.instance(coordinate)
        )).thenReturn(Mono.just(lease));
        when(authorizations.authorizeStreamingSideEffect(eq(lease), anySupplier()))
                .thenAnswer(invocation -> Flux.from(publisherFrom(invocation)));
        when(authorizations.authorizeSideEffect(eq(lease), anyMonoSupplier()))
                .thenAnswer(invocation -> monoFrom(invocation));
        return authorizations;
    }

    @SuppressWarnings("unchecked")
    private static Publisher<Object> publisherFrom(org.mockito.invocation.InvocationOnMock invocation) {
        Supplier<? extends Publisher<Object>> supplier = invocation.getArgument(1);
        return supplier.get();
    }

    @SuppressWarnings("unchecked")
    private static Mono<Object> monoFrom(org.mockito.invocation.InvocationOnMock invocation) {
        Supplier<? extends Mono<Object>> supplier = invocation.getArgument(1);
        return supplier.get();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Supplier<? extends Publisher<Object>> anySupplier() {
        return (Supplier) any(Supplier.class);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Supplier<? extends Mono<Object>> anyMonoSupplier() {
        return (Supplier) any(Supplier.class);
    }

    private static BackgroundAuthorizationLease lease(String coordinate) {
        AuthorizationResourceScope scope = AuthorizationResourceScope.instance(coordinate);
        return BackgroundAuthorizationLease.local(new BackgroundAuthorizationSnapshot(
                UUID.randomUUID(),
                "stamp",
                IamPermissionCatalog.PLATFORM_USE,
                scope,
                Instant.parse("2026-07-16T00:00:00Z")
        ));
    }

    @SuppressWarnings("unchecked")
    private WebSocketSession session(URI uri, Flux<WebSocketMessage> inbound) {
        WebSocketSession session = mock(WebSocketSession.class);
        HandshakeInfo handshake = mock(HandshakeInfo.class);
        when(session.getId()).thenReturn(UUID.randomUUID().toString());
        when(session.getHandshakeInfo()).thenReturn(handshake);
        when(handshake.getUri()).thenReturn(uri);
        when(session.receive()).thenReturn(inbound);
        when(session.send(any(Publisher.class))).thenAnswer(invocation ->
                Flux.from((Publisher<WebSocketMessage>) invocation.getArgument(0)).then());
        when(session.textMessage(anyString())).thenAnswer(invocation -> message(invocation.getArgument(0)));
        when(session.close(CloseStatus.POLICY_VIOLATION)).thenReturn(Mono.empty());
        return session;
    }

    private static WebSocketMessage message(String payload) {
        return new WebSocketMessage(
                WebSocketMessage.Type.TEXT,
                DefaultDataBufferFactory.sharedInstance.wrap(payload.getBytes(StandardCharsets.UTF_8))
        );
    }
}
