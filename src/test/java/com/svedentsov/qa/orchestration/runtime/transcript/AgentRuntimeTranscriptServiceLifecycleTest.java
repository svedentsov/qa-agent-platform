package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptServiceLifecycleTest {

    private static final Instant NOW = Instant.parse("2026-07-12T11:00:00Z");

    @Test
    void persistsRunStartThenDecisionAndPendingApprovalObservationBeforeExecutionCanContinue() {
        StartCheckpointRepository repository = new StartCheckpointRepository();
        Fixture fixture = new Fixture(true, repository);
        AgentRuntimeState state = fixture.state();
        AgentRuntimeNativeRunRecord run = fixture.run(AgentRuntimeNativeRunStatus.RUNNING);
        AgentRuntimeNativeEventRecord started = fixture.event(
                fixture.correlation, AgentRuntimeNativeEventType.RUN_STARTED, null,
                AgentRuntimeActionSafety.TERMINAL, "RUNNING");
        repository.insertedRun = run;
        repository.started = started;

        StepVerifier.create(fixture.service.begin(state))
                .expectNext(state)
                .verifyComplete();

        AgentRuntimeCorrelationIds toolCorrelation = fixture.correlation.withNewToolCallId();
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                "knowledge-index",
                Map.of("query", "release readiness", "limit", 2),
                "find verification evidence"
        );
        repository.decision = fixture.event(
                toolCorrelation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                toolCorrelation.toolCallId(),
                AgentRuntimeActionSafety.PURE_READ,
                null
        );

        StepVerifier.create(fixture.service.checkpointDecision(toolCorrelation, decision, 0))
                .expectNext(decision)
                .verifyComplete();

        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeObservation pendingApproval = new AgentRuntimeObservation(
                "knowledge-index",
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "publish requires approval",
                Map.of("evidenceIds", List.of(evidenceId))
        );
        repository.observation = fixture.event(
                toolCorrelation,
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                toolCorrelation.toolCallId(),
                AgentRuntimeActionSafety.SIDE_EFFECT,
                AgentRuntimeObservation.Status.PENDING_APPROVAL.name()
        );

        StepVerifier.create(fixture.service.checkpointObservation(
                        toolCorrelation, decision, pendingApproval, 0, 1))
                .expectNext(pendingApproval)
                .verifyComplete();

        StepVerifier.create(fixture.service.checkpointDecision(
                        toolCorrelation, AgentRuntimeDecision.finalAnswer("never execute"), 1))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentRuntimeTranscriptException.class)
                        .hasMessageContaining("Terminal planner decisions"))
                .verify();
    }

    @Test
    void acceptsOnlyAnExactImmutableReplayOfAnAlreadyCreatedRun() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeState state = fixture.state();
        AgentRuntimeNativeRunRecord exact = fixture.run(AgentRuntimeNativeRunStatus.RUNNING);
        when(fixture.repository.insertRun(
                eq(fixture.correlation),
                eq(fixture.catalog.profile().name()),
                eq(fixture.catalog.toolsetFingerprint()),
                anyString())).thenReturn(Mono.empty());
        when(fixture.repository.findRun(fixture.correlation.runId())).thenReturn(Mono.just(exact));

        StepVerifier.create(fixture.service.begin(state))
                .expectNext(state)
                .verifyComplete();
        verify(fixture.repository, never()).appendRunStarted(eq(fixture.correlation), anyString());

        Fixture changed = new Fixture(true);
        AgentRuntimeState changedState = changed.state();
        AgentRuntimeNativeRunRecord incompatible = new AgentRuntimeNativeRunRecord(
                changed.correlation.runId(),
                changed.correlation.sessionId(),
                changed.correlation.branchId(),
                changed.correlation.turnId(),
                changed.correlation.taskId(),
                AgentRuntimeNativeRunStatus.RUNNING,
                changed.catalog.profile().name(),
                "different-toolset",
                changed.codec.encodeSeed(changedState),
                "seed-hash",
                1,
                0,
                0,
                null,
                null,
                null,
                null,
                null,
                NOW,
                NOW,
                null,
                1
        );
        when(changed.repository.insertRun(
                eq(changed.correlation),
                eq(changed.catalog.profile().name()),
                eq(changed.catalog.toolsetFingerprint()),
                anyString())).thenReturn(Mono.empty());
        when(changed.repository.findRun(changed.correlation.runId())).thenReturn(Mono.just(incompatible));

        StepVerifier.create(changed.service.begin(changedState))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentRuntimeTranscriptException.class)
                        .hasMessageContaining("different immutable input"))
                .verify();
    }

    @Test
    void terminalAndCancellationOperationsPersistExactlyOneDurableOutcome() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeResult completed = new AgentRuntimeResult(
                "verification completed", false, List.of(), List.of(), AgentRuntimeStatus.COMPLETED,
                java.util.List.of());
        when(fixture.repository.completeRunFenced(
                eq(fixture.correlation),
                eq(AgentRuntimeNativeRunStatus.COMPLETED),
                eq(completed.finalAnswer()),
                isNull(),
                anyString(),
                isNull())).thenReturn(Mono.just(fixture.event(
                fixture.correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                null,
                AgentRuntimeActionSafety.TERMINAL,
                AgentRuntimeNativeRunStatus.COMPLETED.name()
        )));

        StepVerifier.create(fixture.service.complete(fixture.correlation, completed))
                .expectNext(completed)
                .verifyComplete();

        AgentRuntimeResult awaitingApproval = new AgentRuntimeResult(
                "awaiting reviewer", false, List.of(), List.of(), AgentRuntimeStatus.PENDING_APPROVAL,
                java.util.List.of());
        StepVerifier.create(fixture.service.complete(fixture.correlation, awaitingApproval))
                .expectNext(awaitingApproval)
                .verifyComplete();

        when(fixture.repository.completeRun(
                eq(fixture.correlation),
                eq(AgentRuntimeNativeRunStatus.CANCELLED),
                eq("user cancelled"),
                eq(AgentRuntimeStatus.CANCELLED.name()),
                anyString())).thenReturn(Mono.just(fixture.event(
                fixture.correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                null,
                AgentRuntimeActionSafety.TERMINAL,
                AgentRuntimeNativeRunStatus.CANCELLED.name()
        )));
        StepVerifier.create(fixture.service.cancel(fixture.correlation, "user cancelled"))
                .verifyComplete();

        when(fixture.repository.completeRunsForTask(
                eq(fixture.correlation.taskId()),
                eq(AgentRuntimeNativeRunStatus.CANCELLED),
                eq("task cancelled"),
                eq(AgentRuntimeStatus.CANCELLED.name()),
                anyString())).thenReturn(Flux.just(fixture.event(
                fixture.correlation,
                AgentRuntimeNativeEventType.RUN_TERMINAL,
                null,
                AgentRuntimeActionSafety.TERMINAL,
                AgentRuntimeNativeRunStatus.CANCELLED.name()
        )));
        StepVerifier.create(fixture.service.cancelByTaskId(fixture.correlation.taskId(), "task cancelled"))
                .verifyComplete();
    }

    @Test
    void unresolvedSideEffectsAreMovedToManualRecoveryInsteadOfBeingSilentlyRetried() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeCorrelationIds toolCorrelation = fixture.correlation.withNewToolCallId();
        AgentRuntimeNativeEventRecord pendingSideEffect = fixture.event(
                toolCorrelation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                toolCorrelation.toolCallId(),
                AgentRuntimeActionSafety.SIDE_EFFECT,
                null
        );
        AgentRuntimeResult failed = new AgentRuntimeResult(
                "worker stopped", false, List.of(), List.of(), AgentRuntimeStatus.FAILED,
                java.util.List.of());
        when(fixture.repository.findEvents(fixture.correlation.runId())).thenReturn(Flux.just(pendingSideEffect));
        when(fixture.repository.markAmbiguousRecoveryAction(
                eq(fixture.correlation.runId()),
                eq(toolCorrelation.toolCallId()),
                eq(AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()),
                anyString(),
                isNull())).thenReturn(Mono.just(fixture.event(
                toolCorrelation,
                AgentRuntimeNativeEventType.RECOVERY_ACTION_REQUIRED,
                toolCorrelation.toolCallId(),
                AgentRuntimeActionSafety.SIDE_EFFECT,
                AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()
        )));

        StepVerifier.create(fixture.service.complete(fixture.correlation, failed))
                .expectNext(failed)
                .verifyComplete();
        verify(fixture.repository, never()).completeRunFenced(
                eq(fixture.correlation),
                eq(AgentRuntimeNativeRunStatus.FAILED),
                anyString(),
                anyString(),
                anyString(),
                isNull());
    }

    @Test
    void disabledTranscriptLeavesRuntimeStateUntouchedAndDoesNotAccessPersistence() {
        Fixture fixture = new Fixture(false);
        AgentRuntimeState state = fixture.state();
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "tool", AgentRuntimeObservation.Status.SUCCESS, "done", Map.of());

        StepVerifier.create(fixture.service.begin(state)).expectNext(state).verifyComplete();
        StepVerifier.create(fixture.service.checkpointObservation(
                        fixture.correlation.withNewToolCallId(), null, observation, 0, 1))
                .expectNext(observation)
                .verifyComplete();
        StepVerifier.create(fixture.service.cancel(fixture.correlation, "not persisted"))
                .verifyComplete();
        verifyNoInteractions(fixture.repository);
    }

    private static final class Fixture {

        private final AgentRuntimeTranscriptRepository repository;
        private final AgentWorkflowProperties properties = new AgentWorkflowProperties();
        private final AgentRuntimeTranscriptCodec codec = new AgentRuntimeTranscriptCodec(new ObjectMapper());
        private final AgentRuntimeCorrelationIds correlation = correlation();
        private final AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, NOW, List.of(), List.of());
        private final AgentDurableContextPacketSnapshot durablePacket = new AgentDurableContextPacketSnapshot(
                "{}", "a".repeat(64), "test-key", AgentContextPacket.HARDENED_SCHEMA_VERSION,
                NOW.plusSeconds(300));
        private final AgentRuntimeTranscriptService service;

        private Fixture(boolean enabled) {
            this(enabled, mock(AgentRuntimeTranscriptRepository.class));
        }

        private Fixture(boolean enabled, AgentRuntimeTranscriptRepository repository) {
            this.repository = repository;
            properties.setNativeToolTranscriptEnabled(enabled);
            AgentContextPacketService packets = mock(AgentContextPacketService.class);
            AgentContextPacket packet = mock(AgentContextPacket.class);
            when(packets.enabled()).thenReturn(true);
            when(packets.issueForRecovery(any(AgentRuntimeState.class), anyString()))
                    .thenReturn(Mono.just(packet));
            when(packets.durableSnapshot(packet)).thenReturn(durablePacket);
            service = new AgentRuntimeTranscriptService(repository, codec, properties, () -> NOW, packets);
        }

        private AgentRuntimeState state() {
            UniversalRequest request = new UniversalRequest(
                    "verify release", correlation.sessionId(), null, null,
                    List.of(), null, null, List.of(), List.of(), List.of(), List.of(), null,
                    InteractionMode.AGENT, correlation.turnId());
            return new AgentRuntimeState(
                    request,
                    new AgentContext(correlation.sessionId(), "trace-99",
                            Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                    catalog,
                    List.of(),
                    0
            );
        }

        private AgentRuntimeNativeRunRecord run(AgentRuntimeNativeRunStatus status) {
            AgentRuntimeState state = state();
            String seed = codec.attachRecoveryPacket(codec.encodeSeed(state), durablePacket);
            return new AgentRuntimeNativeRunRecord(
                    correlation.runId(), correlation.sessionId(), correlation.branchId(),
                    correlation.turnId(), correlation.taskId(), status,
                    catalog.profile().name(), catalog.toolsetFingerprint(), seed,
                    codec.payloadFingerprint(seed), 1, 0, 0, null, null,
                    null, null, null, NOW, NOW, null, 1
            );
        }

        private AgentRuntimeNativeEventRecord event(
                AgentRuntimeCorrelationIds eventCorrelation,
                AgentRuntimeNativeEventType type,
                UUID toolCallId,
                AgentRuntimeActionSafety safety,
                String outcomeStatus
        ) {
            return new AgentRuntimeNativeEventRecord(
                    UUID.randomUUID(),
                    eventCorrelation.runId(),
                    eventCorrelation.sessionId(),
                    eventCorrelation.branchId(),
                    eventCorrelation.turnId(),
                    eventCorrelation.taskId(),
                    1,
                    type,
                    toolCallId,
                    type == AgentRuntimeNativeEventType.DECISION_PENDING
                            ? AgentRuntimeDecisionType.SOURCE_SEARCH.name() : null,
                    safety,
                    type == AgentRuntimeNativeEventType.DECISION_PENDING ? "idempotency-key" : null,
                    outcomeStatus,
                    null,
                    "{}",
                    "payload-hash",
                    "{}",
                    List.of(),
                    NOW
            );
        }
    }

    private static final class StartCheckpointRepository extends AgentRuntimeTranscriptRepository {

        private AgentRuntimeNativeRunRecord insertedRun;
        private AgentRuntimeNativeEventRecord started;
        private AgentRuntimeNativeEventRecord decision;
        private AgentRuntimeNativeEventRecord observation;

        private StartCheckpointRepository() {
            super(mock(org.springframework.r2dbc.core.DatabaseClient.class), namespace -> UUID.randomUUID());
        }

        @Override
        Mono<AgentRuntimeNativeRunRecord> insertRun(
                AgentRuntimeCorrelationIds correlation,
                String capabilityProfile,
                String toolsetFingerprint,
                String seedPayloadJson
        ) {
            return Mono.just(insertedRun);
        }

        @Override
        Mono<AgentRuntimeNativeEventRecord> appendRunStarted(
                AgentRuntimeCorrelationIds correlation,
                String payloadJson
        ) {
            return Mono.just(started);
        }

        @Override
        Mono<AgentRuntimeNativeEventRecord> appendDecision(
                AgentRuntimeCorrelationIds correlation,
                String decisionType,
                AgentRuntimeActionSafety actionSafety,
                String idempotencyKey,
                String payloadJson,
                String providerUsageJson
        ) {
            return Mono.just(decision);
        }

        @Override
        Mono<AgentRuntimeNativeEventRecord> appendObservation(
                AgentRuntimeCorrelationIds correlation,
                int expectedIteration,
                int nextAgentCallCount,
                String outcomeStatus,
                String failureCode,
                String payloadJson,
                String providerUsageJson,
                List<UUID> evidenceIds,
                boolean pendingApproval
        ) {
            return Mono.just(observation);
        }

        @Override
        Mono<AgentRuntimeNativeRunRecord> findRun(UUID runId) {
            return Mono.empty();
        }

        @Override
        Mono<AgentRuntimeNativeEventRecord> findToolEvent(
                UUID runId,
                UUID toolCallId,
                AgentRuntimeNativeEventType eventType
        ) {
            return Mono.empty();
        }
    }

    private static AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }
}
