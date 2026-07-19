package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCancellationOutcome;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCancellationResult;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationDatabaseClock;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationKind;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationParentCoordinates;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationStatus;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationTopology;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeAsyncDelegationControllerScopeTest {

    @Test
    void anotherSessionCannotReadOrCancelDelegationHandle() {
        AgentAsyncDelegationRegistry registry = mock(AgentAsyncDelegationRegistry.class);
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        DelegationDatabaseClock clock = mock(DelegationDatabaseClock.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentRuntimeAsyncDelegationController controller = new AgentRuntimeAsyncDelegationController(
                registry, store, clock, authorizer);
        UUID handleId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                handleId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "test-agent",
                "test",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of("sessionId", sessionId.toString()),
                "",
                ""
        );
        when(store.find(handleId)).thenReturn(Mono.empty());
        when(registry.find(handleId)).thenReturn(Optional.of(entry));
        when(authorizer.verifyRequiredSession(sessionId))
                .thenReturn(Mono.error(new AccessDeniedException("another session")));

        StepVerifier.create(controller.getAsyncDelegation(handleId))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(controller.cancelAsyncDelegation(handleId, null))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(registry, never()).cancel(any(), any());
    }

    @Test
    void unscopedInterruptAllIsRejectedBeforeRegistryAccess() {
        AgentAsyncDelegationRegistry registry = mock(AgentAsyncDelegationRegistry.class);
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        DelegationDatabaseClock clock = mock(DelegationDatabaseClock.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentRuntimeAsyncDelegationController controller = new AgentRuntimeAsyncDelegationController(
                registry, store, clock, authorizer);

        StepVerifier.create(controller.interruptAllAsyncDelegations(null, null, null))
                .expectErrorMatches(error -> error instanceof org.springframework.web.server.ResponseStatusException response
                        && response.getStatusCode().value() == 400)
                .verify();

        verify(registry, never()).listByParent(any(), any());
        verify(registry, never()).interruptAllPersisted(any(), any(), any());
        verifyNoInteractions(store, clock, authorizer);
    }

    @Test
    void scopedInterruptAllChecksEveryHandleBeforeCancellation() {
        AgentAsyncDelegationRegistry registry = mock(AgentAsyncDelegationRegistry.class);
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        DelegationDatabaseClock clock = mock(DelegationDatabaseClock.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentRuntimeAsyncDelegationController controller = new AgentRuntimeAsyncDelegationController(
                registry, store, clock, authorizer);
        UUID parentId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                UUID.randomUUID(),
                parentId,
                UUID.randomUUID(),
                "test-agent",
                "test",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of("sessionId", sessionId.toString()),
                "",
                ""
        );
        when(store.list(parentId, sessionId, 200)).thenReturn(reactor.core.publisher.Flux.empty());
        when(store.find(entry.handleId())).thenReturn(Mono.empty());
        when(registry.listByParent(parentId, sessionId)).thenReturn(List.of(entry));
        when(authorizer.verifyRequiredSession(sessionId)).thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.interruptAllAsyncDelegations(parentId, sessionId, null))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(registry, never()).cancelPersisted(any(), any());
    }

    @Test
    void sessionOnlyListUsesDurableStoreAndPerRowAuthorization() {
        AgentAsyncDelegationRegistry registry = mock(AgentAsyncDelegationRegistry.class);
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        DelegationDatabaseClock clock = mock(DelegationDatabaseClock.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        UUID sessionId = UUID.randomUUID();
        DelegationHandle handle = durableHandle(sessionId, DelegationStatus.READY);
        when(authorizer.verifyRequiredSession(sessionId)).thenReturn(Mono.empty());
        when(store.list(null, sessionId, 200)).thenReturn(reactor.core.publisher.Flux.just(handle));
        when(registry.listByParent(null, sessionId)).thenReturn(List.of());
        AgentRuntimeAsyncDelegationController controller = new AgentRuntimeAsyncDelegationController(
                registry, store, clock, authorizer);

        StepVerifier.create(controller.listAsyncDelegations(null, sessionId))
                .assertNext(entry -> org.assertj.core.api.Assertions.assertThat(entry.handleId())
                        .isEqualTo(handle.handleId()))
                .verifyComplete();

        verify(store).list(isNull(), eq(sessionId), eq(200));
        verify(authorizer, org.mockito.Mockito.atLeast(2)).verifyRequiredSession(sessionId);
    }

    @Test
    void durableCancelUsesTrustedContextActorAndReportsTerminalRace() {
        AgentAsyncDelegationRegistry registry = mock(AgentAsyncDelegationRegistry.class);
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        DelegationDatabaseClock clock = mock(DelegationDatabaseClock.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        UUID sessionId = UUID.randomUUID();
        Instant databaseNow = Instant.parse("2026-07-11T12:00:00Z");
        DelegationHandle handle = durableHandle(sessionId, DelegationStatus.SUCCEEDED);
        when(store.find(handle.handleId())).thenReturn(Mono.just(handle));
        when(authorizer.verifyRequiredSession(sessionId)).thenReturn(Mono.empty());
        when(clock.now()).thenReturn(Mono.just(databaseNow));
        when(store.requestCancellation(
                handle.handleId(), "trusted-user", "terminal race", databaseNow))
                .thenReturn(Mono.just(new DelegationCancellationResult(
                        handle.handleId(), DelegationCancellationOutcome.NOT_CANCELLABLE)));
        AgentRuntimeAsyncDelegationController controller = new AgentRuntimeAsyncDelegationController(
                registry, store, clock, authorizer);

        StepVerifier.create(controller.cancelAsyncDelegation(
                        handle.handleId(),
                        new AgentRuntimeAsyncDelegationApiDtos.DecisionRequest(
                                "malicious-body-user", "malicious-body-actor", null, "terminal race"))
                .contextWrite(context -> context.put(
                        RequestIdentity.CONTEXT_KEY,
                        RequestIdentity.serverFixed(
                                "trusted-user", "trusted-user", List.of(), List.of(), List.of(), List.of()))))
                .assertNext(result -> org.assertj.core.api.Assertions.assertThat(result.outcome())
                        .isEqualTo("NOT_CANCELLABLE"))
                .verifyComplete();

        verify(store).requestCancellation(
                handle.handleId(), "trusted-user", "terminal race", databaseNow);
        verify(store, never()).requestCancellation(
                eq(handle.handleId()), eq("malicious-body-user"), any(), any());
    }

    private static DelegationHandle durableHandle(UUID sessionId, DelegationStatus status) {
        UUID turnId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        return new DelegationHandle(
                UUID.randomUUID(),
                "delegation:test:" + UUID.randomUUID(),
                "a".repeat(64),
                DelegationKind.BACKGROUND_CHILD,
                new DelegationParentCoordinates(
                        UUID.randomUUID(), sessionId, UUID.randomUUID(), turnId, turnId,
                        UUID.randomUUID(), UUID.randomUUID()),
                DelegationTopology.child(UUID.randomUUID(), null),
                "qa-specialist",
                "b".repeat(64),
                status,
                now,
                0,
                4,
                now,
                now,
                status.terminal() ? now : null,
                0);
    }
}
