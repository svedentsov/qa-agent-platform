package com.svedentsov.qa.orchestration.runtime.delegation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentChildRuntimeLauncher;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentDurableDelegationAuthorizationTest {

    @Test
    void successfulExecutionCommitsThePreassignedChildRunInsteadOfTheExecutionAlias() {
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        AgentDurableDelegationInvocationMapper mapper = mock(AgentDurableDelegationInvocationMapper.class);
        AgentChildRuntimeLauncher launcher = mock(AgentChildRuntimeLauncher.class);
        DurableDelegationProperties properties = mock(DurableDelegationProperties.class);
        DelegationDatabaseClock databaseClock = mock(DelegationDatabaseClock.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        UUID handleId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        DelegationClaim claim = mock(DelegationClaim.class);
        BackgroundAuthorizationLease accessLease = mock(BackgroundAuthorizationLease.class);
        AgentDurableDelegationInvocationMapper.RestoredInvocation restored =
                new AgentDurableDelegationInvocationMapper.RestoredInvocation(
                        handleId,
                        AgentRuntimeDecision.delegateTask(
                                "read-only-checklist", Map.of("subtask", "check"), "delegated"),
                        mock(UniversalRequest.class),
                        new AgentContext(Map.of()),
                        "read-only-checklist",
                        parentExecutionId,
                        childRunId,
                        childExecutionId,
                        accessLease);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of());
        Instant databaseNow = Instant.parse("2026-07-16T01:35:00Z");
        when(claim.handleId()).thenReturn(handleId);
        when(mapper.restoreClaimed(claim)).thenReturn(Mono.just(restored));
        when(launcher.execute(restored)).thenReturn(Mono.just(observation));
        when(properties.getHeartbeatInterval()).thenReturn(Duration.ofHours(1));
        when(authorization.<AgentRuntimeObservation>authorizeStreamingSideEffect(
                eq(accessLease), any())).thenAnswer(invocation -> {
                    Supplier<? extends Publisher<AgentRuntimeObservation>> sideEffect =
                            invocation.getArgument(1);
                    return Flux.from(sideEffect.get());
                });
        when(databaseClock.now()).thenReturn(Mono.just(databaseNow));
        when(store.commitResult(eq(claim), any(), eq(databaseNow)))
                .thenReturn(Mono.error(new IllegalStateException("stop-after-capture")));
        when(store.acknowledgeCancellation(eq(claim), eq(databaseNow)))
                .thenReturn(Mono.just(false));
        AgentDurableDelegationExecutionCoordinator coordinator =
                new AgentDurableDelegationExecutionCoordinator(
                        store,
                        mapper,
                        launcher,
                        properties,
                        databaseClock,
                        new ObjectMapper().findAndRegisterModules(),
                        authorization);

        StepVerifier.create(coordinator.execute(claim))
                .expectErrorMessage("stop-after-capture")
                .verify();

        ArgumentCaptor<DelegationResultDraft> result =
                ArgumentCaptor.forClass(DelegationResultDraft.class);
        verify(store).commitResult(eq(claim), result.capture(), eq(databaseNow));
        assertThat(result.getValue().childRunId())
                .isEqualTo(childRunId)
                .isNotEqualTo(childExecutionId);
    }

    @Test
    void staleRestartSafeLeaseIsRejectedBeforeTheChildLauncherIsInvoked() {
        DurableDelegationStore store = mock(DurableDelegationStore.class);
        AgentDurableDelegationInvocationMapper mapper = mock(AgentDurableDelegationInvocationMapper.class);
        AgentChildRuntimeLauncher launcher = mock(AgentChildRuntimeLauncher.class);
        DurableDelegationProperties properties = mock(DurableDelegationProperties.class);
        DelegationDatabaseClock databaseClock = mock(DelegationDatabaseClock.class);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        UUID handleId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        DelegationClaim claim = mock(DelegationClaim.class);
        BackgroundAuthorizationLease accessLease = mock(BackgroundAuthorizationLease.class);
        AgentDurableDelegationInvocationMapper.RestoredInvocation restored =
                new AgentDurableDelegationInvocationMapper.RestoredInvocation(
                        handleId,
                        AgentRuntimeDecision.delegateTask(
                                "read-only-checklist",
                                Map.of("subtask", "check"),
                                "delegated"),
                        mock(UniversalRequest.class),
                        new AgentContext(Map.of()),
                         "read-only-checklist",
                         parentExecutionId,
                         childRunId,
                         childExecutionId,
                        accessLease);
        Instant databaseNow = Instant.parse("2026-07-16T01:30:00Z");
        when(claim.handleId()).thenReturn(handleId);
        when(mapper.restoreClaimed(claim)).thenReturn(Mono.just(restored));
        when(properties.getHeartbeatInterval()).thenReturn(Duration.ofHours(1));
        when(authorization.authorizeStreamingSideEffect(eq(accessLease), any()))
                .thenReturn(Flux.error(new StaleBackgroundAuthorizationException()));
        when(databaseClock.now()).thenReturn(Mono.just(databaseNow));
        when(store.commitResult(eq(claim), any(), eq(databaseNow)))
                .thenReturn(Mono.error(new IllegalStateException("commit-stop")));
        when(store.acknowledgeCancellation(eq(claim), eq(databaseNow)))
                .thenReturn(Mono.just(false));
        AgentDurableDelegationExecutionCoordinator coordinator =
                new AgentDurableDelegationExecutionCoordinator(
                        store,
                        mapper,
                        launcher,
                        properties,
                        databaseClock,
                        new ObjectMapper().findAndRegisterModules(),
                        authorization);

        StepVerifier.create(coordinator.execute(claim))
                .expectErrorMessage("commit-stop")
                .verify();

        verify(authorization).authorizeStreamingSideEffect(eq(accessLease), any());
        verifyNoInteractions(launcher);
    }
}
