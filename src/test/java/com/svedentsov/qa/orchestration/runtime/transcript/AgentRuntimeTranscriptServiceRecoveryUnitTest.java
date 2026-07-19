package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;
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
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptServiceRecoveryUnitTest {

    private static final Instant NOW = Instant.parse("2026-07-14T10:30:00Z");

    @Test
    void coversDisabledMaintenanceAndRecoveryLeaseOutcomes() {
        Fixture disabled = new Fixture(false);
        disabled.service.configureTelemetry(null);
        disabled.service.configureDurableQueueMetrics(null);
        assertThat(disabled.service.enabled()).isFalse();
        assertThat(disabled.service.findRecoverable(2).collectList().block()).isEmpty();
        assertThat(disabled.service.findRunsByTask(disabled.correlation.taskId())
            .collectList().block()).isEmpty();
        assertThat(disabled.service.deleteTerminalBefore(NOW).block()).isZero();
        assertThat(disabled.service.count(AgentRuntimeNativeRunStatus.RUNNING).block()).isZero();
        assertCode(() -> disabled.service.claimRecovery(
            disabled.correlation.runId(), "worker", UUID.randomUUID()).block(),
            AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED);
        assertCode(() -> disabled.service.reconstruct(
            disabled.correlation.runId(), disabled.catalog).block(),
            AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED);

        Fixture enabled = new Fixture(true);
        DurableQueueMetrics metrics = mock(DurableQueueMetrics.class);
        enabled.service.configureDurableQueueMetrics(metrics);
        AgentRuntimeNativeRunRecord run = enabled.run(
            AgentRuntimeNativeRunStatus.RESUME_PENDING, 1, 0, 0, UUID.randomUUID());
        UUID lease = run.leaseToken();
        when(enabled.repository.findRecoverable(eq(2), any(Instant.class)))
            .thenReturn(Flux.just(run));
        when(enabled.repository.findRunsByTask(enabled.correlation.taskId()))
            .thenReturn(Flux.just(run));
        when(enabled.repository.claimRecovery(eq(run.runId()), eq("worker"), eq(lease),
            any(Instant.class), any(Instant.class))).thenReturn(Mono.just(run));
        when(enabled.repository.resumeClaimedRun(run.runId(), lease)).thenReturn(Mono.just(run));
        when(enabled.repository.deleteTerminalBefore(NOW, 1)).thenReturn(Mono.just(4L));
        when(enabled.repository.countByStatus(AgentRuntimeNativeRunStatus.RESUME_PENDING))
            .thenReturn(Mono.just(1L));

        assertThat(enabled.service.findRecoverable(2).collectList().block()).containsExactly(run);
        assertThat(enabled.service.findRunsByTask(enabled.correlation.taskId())
            .collectList().block()).containsExactly(run);
        assertThat(enabled.service.claimRecovery(run.runId(), "worker", lease).block())
            .isEqualTo(run);
        assertThat(enabled.service.resumeClaimed(run.runId(), lease).block()).isEqualTo(run);
        assertThat(enabled.service.deleteTerminalBefore(NOW).block()).isEqualTo(4L);
        assertThat(enabled.service.count(AgentRuntimeNativeRunStatus.RESUME_PENDING).block())
            .isOne();
        verify(metrics).recordOperation(any(), any(), any(), any());

        when(enabled.repository.claimRecovery(eq(run.runId()), eq("other"), eq(lease),
            any(Instant.class), any(Instant.class))).thenReturn(Mono.empty());
        assertCode(() -> enabled.service.claimRecovery(run.runId(), "other", lease).block(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);
        UUID staleLease = UUID.randomUUID();
        when(enabled.repository.resumeClaimedRun(run.runId(), staleLease))
            .thenReturn(Mono.empty());
        assertCode(() -> enabled.service.resumeClaimed(run.runId(), staleLease).block(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);
    }

    @Test
    void reconstructsEmptyPendingAndObservedTranscripts() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeDecision decision = fixture.decision();
        UUID tool = UUID.randomUUID();
        AgentRuntimeNativeEventRecord started = fixture.event(
            AgentRuntimeNativeEventType.RUN_STARTED, 1, null, "{}");
        AgentRuntimeNativeEventRecord pending = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 2, tool,
            fixture.codec.encodeDecision(decision, 0));

        AgentRuntimeNativeRunRecord pendingRun = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 2, 0, 0, null);
        when(fixture.repository.findRun(pendingRun.runId())).thenReturn(Mono.just(pendingRun));
        when(fixture.repository.findEvents(pendingRun.runId()))
            .thenReturn(Flux.just(started, pending));
        AgentRuntimeRecoverySnapshot pendingSnapshot = fixture.service
            .reconstruct(pendingRun.runId(), fixture.catalog).block();
        assertThat(pendingSnapshot).isNotNull();
        assertThat(pendingSnapshot.hasPendingDecision()).isTrue();
        assertThat(pendingSnapshot.pendingToolCallId()).isEqualTo(tool);
        assertThat(pendingSnapshot.pendingDecision().type())
            .isEqualTo(AgentRuntimeDecisionType.SOURCE_SEARCH);

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
            "knowledge-index", AgentRuntimeObservation.Status.SUCCESS, "found", Map.of());
        AgentRuntimeNativeEventRecord observed = fixture.event(
            AgentRuntimeNativeEventType.OBSERVATION_COMMITTED, 3, tool,
            fixture.codec.encodeObservation(observation, 0));
        AgentRuntimeNativeRunRecord observedRun = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 3, 1, 1, null);
        when(fixture.repository.findRun(observedRun.runId())).thenReturn(Mono.just(observedRun));
        when(fixture.repository.findEvents(observedRun.runId()))
            .thenReturn(Flux.just(started, pending, observed));
        AgentRuntimeRecoverySnapshot observedSnapshot = fixture.service
            .reconstruct(observedRun.runId(), fixture.catalog).block();
        assertThat(observedSnapshot).isNotNull();
        assertThat(observedSnapshot.hasPendingDecision()).isFalse();
        assertThat(observedSnapshot.state().observations()).hasSize(1);

        AgentRuntimeNativeRunRecord emptyRun = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 0, 0, 0, null);
        when(fixture.repository.findRun(emptyRun.runId())).thenReturn(Mono.just(emptyRun));
        when(fixture.repository.findEvents(emptyRun.runId())).thenReturn(Flux.empty());
        assertThat(fixture.service.reconstruct(emptyRun.runId(), fixture.catalog).block()
            .hasPendingDecision()).isFalse();
    }

    @Test
    void rejectsEveryInvalidTranscriptOrderingAndCoordinateBoundary() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeNativeRunRecord run = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 1, 0, 0, null);
        AgentRuntimeNativeEventRecord valid = fixture.event(
            AgentRuntimeNativeEventType.RUN_STARTED, 1, null, "{}");

        when(fixture.repository.findRun(run.runId())).thenReturn(Mono.empty());
        assertCode(() -> fixture.service.reconstruct(run.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentCapabilityCatalog changedCatalog = new AgentCapabilityCatalog(
            1, CapabilityProfile.CHAT, NOW, List.of(), List.of());
        when(fixture.repository.findRun(run.runId())).thenReturn(Mono.just(run));
        assertCode(() -> fixture.service.reconstruct(run.runId(), changedCatalog).block(),
            AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED);

        List<AgentRuntimeNativeEventRecord> badCoordinates = List.of(
            fixture.copy(valid, 2, valid.runId(), valid.sessionId(), valid.branchId(),
                valid.turnId(), valid.taskId()),
            fixture.copy(valid, 1, UUID.randomUUID(), valid.sessionId(), valid.branchId(),
                valid.turnId(), valid.taskId()),
            fixture.copy(valid, 1, valid.runId(), UUID.randomUUID(), valid.branchId(),
                valid.turnId(), valid.taskId()),
            fixture.copy(valid, 1, valid.runId(), valid.sessionId(), UUID.randomUUID(),
                valid.turnId(), valid.taskId()),
            fixture.copy(valid, 1, valid.runId(), valid.sessionId(), valid.branchId(),
                UUID.randomUUID(), valid.taskId()),
            fixture.copy(valid, 1, valid.runId(), valid.sessionId(), valid.branchId(),
                valid.turnId(), UUID.randomUUID()));
        for (AgentRuntimeNativeEventRecord bad : badCoordinates) {
            fixture.stub(run, List.of(bad));
            assertCode(() -> fixture.service.reconstruct(run.runId(), fixture.catalog).block(),
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
        }

        AgentRuntimeNativeRunRecord wrongSize = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 2, 0, 0, null);
        fixture.stub(wrongSize, List.of(valid));
        assertCode(() -> fixture.service.reconstruct(wrongSize.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentRuntimeNativeEventRecord decision = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 1, UUID.randomUUID(),
            fixture.codec.encodeDecision(fixture.decision(), 0));
        fixture.stub(run, List.of(decision));
        assertCode(() -> fixture.service.reconstruct(run.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentRuntimeNativeEventRecord orphan = fixture.event(
            AgentRuntimeNativeEventType.OBSERVATION_COMMITTED, 2, UUID.randomUUID(),
            fixture.codec.encodeObservation(new AgentRuntimeObservation(
                "tool", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of()), 0));
        AgentRuntimeNativeRunRecord twoEvents = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 2, 1, 0, null);
        fixture.stub(twoEvents, List.of(valid, orphan));
        assertCode(() -> fixture.service.reconstruct(twoEvents.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.TOOL_PAIR_MISSING);

        AgentRuntimeNativeEventRecord terminal = fixture.event(
            AgentRuntimeNativeEventType.RUN_TERMINAL, 2, null, "{}");
        fixture.stub(twoEvents, List.of(valid, terminal));
        assertCode(() -> fixture.service.reconstruct(twoEvents.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentRuntimeNativeRunRecord completed = fixture.run(
            AgentRuntimeNativeRunStatus.COMPLETED, 1, 0, 0, null);
        fixture.stub(completed, List.of(valid));
        assertCode(() -> fixture.service.reconstruct(completed.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        UUID firstTool = UUID.randomUUID();
        UUID secondTool = UUID.randomUUID();
        AgentRuntimeNativeEventRecord first = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 2, firstTool,
            fixture.codec.encodeDecision(fixture.decision(), 0));
        AgentRuntimeNativeEventRecord second = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 3, secondTool,
            fixture.codec.encodeDecision(fixture.decision(), 0));
        AgentRuntimeNativeRunRecord multiplePending = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 3, 0, 0, null);
        fixture.stub(multiplePending, List.of(valid, first, second));
        assertCode(() -> fixture.service.reconstruct(
            multiplePending.runId(), fixture.catalog).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
    }

    @Test
    void persistsManualRecoveryForSnapshotsAndDerivedPendingDecisions() {
        Fixture fixture = new Fixture(true);
        UUID lease = UUID.randomUUID();
        UUID tool = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimed = fixture.run(
            AgentRuntimeNativeRunStatus.RESUME_PENDING, 2, 0, 0, lease);
        AgentRuntimeRecoverySnapshot snapshot = new AgentRuntimeRecoverySnapshot(
            claimed, fixture.state, 0, fixture.decision(), tool, "key",
            AgentRuntimeActionSafety.SIDE_EFFECT);
        when(fixture.repository.requireRecoveryAction(eq(claimed.runId()), eq(lease), eq(tool),
            eq(AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()), any(String.class)))
            .thenReturn(Mono.just(fixture.event(
                AgentRuntimeNativeEventType.RECOVERY_ACTION_REQUIRED, 3, tool, "{}")));
        fixture.service.requireRecoveryAction(claimed, snapshot).block();

        AgentRuntimeRecoverySnapshot noPending = new AgentRuntimeRecoverySnapshot(
            claimed, fixture.state, 0, null, null, null, null);
        assertCode(() -> fixture.service.requireRecoveryAction(claimed, noPending).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
        AgentRuntimeNativeRunRecord unclaimed = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 1, 0, 0, null);
        assertCode(() -> fixture.service.requireRecoveryAction(unclaimed, snapshot).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentRuntimeNativeEventRecord started = fixture.event(
            AgentRuntimeNativeEventType.RUN_STARTED, 1, null, "{}");
        UUID observedTool = UUID.randomUUID();
        AgentRuntimeNativeEventRecord observedDecision = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 2, observedTool,
            fixture.codec.encodeDecision(fixture.decision(), 0));
        AgentRuntimeNativeEventRecord observation = fixture.event(
            AgentRuntimeNativeEventType.OBSERVATION_COMMITTED, 3, observedTool,
            fixture.codec.encodeObservation(new AgentRuntimeObservation(
                "tool", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of()), 0));
        AgentRuntimeNativeEventRecord pending = fixture.event(
            AgentRuntimeNativeEventType.DECISION_PENDING, 4, tool,
            fixture.codec.encodeDecision(fixture.decision(), 1));
        when(fixture.repository.findEvents(claimed.runId()))
            .thenReturn(Flux.just(started, observedDecision, observation, pending));
        when(fixture.repository.requireRecoveryAction(eq(claimed.runId()), eq(lease), eq(tool),
            eq(AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE.name()), any(String.class)))
            .thenReturn(Mono.just(fixture.event(
                AgentRuntimeNativeEventType.RECOVERY_ACTION_REQUIRED, 5, tool, "{}")));
        fixture.service.requireRecoveryAction(
            claimed, AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE).block();

        when(fixture.repository.findEvents(claimed.runId())).thenReturn(Flux.just(started));
        when(fixture.repository.requireRecoveryAction(eq(claimed.runId()), eq(lease), eq(null),
            eq(AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()), any(String.class)))
            .thenReturn(Mono.just(fixture.event(
                AgentRuntimeNativeEventType.RECOVERY_ACTION_REQUIRED, 2, null, "{}")));
        fixture.service.requireRecoveryAction(
            claimed, (AgentRuntimeTranscriptFailureCode) null).block();

        assertCode(() -> fixture.service.requireRecoveryAction(null,
            AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED).block(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);
        assertCode(() -> fixture.service.requireRecoveryAction(unclaimed,
            AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED).block(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);
    }

    @Test
    void validatesIdempotentCancellationReplaysForTaskAndRun() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeNativeRunRecord cancelled = fixture.run(
            AgentRuntimeNativeRunStatus.CANCELLED, 2, 0, 0, null);
        when(fixture.repository.completeRunsForTask(eq(fixture.correlation.taskId()), any(),
            any(), any(), any())).thenReturn(Flux.empty());
        when(fixture.repository.findRunsByTask(fixture.correlation.taskId()))
            .thenReturn(Flux.just(cancelled));
        fixture.service.cancelByTaskId(fixture.correlation.taskId(), "cancelled").block();

        when(fixture.repository.findRunsByTask(fixture.correlation.taskId()))
            .thenReturn(Flux.empty());
        assertCode(() -> fixture.service.cancelByTaskId(
            fixture.correlation.taskId(), "cancelled").block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        AgentRuntimeNativeRunRecord active = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 1, 0, 0, null);
        when(fixture.repository.findRunsByTask(fixture.correlation.taskId()))
            .thenReturn(Flux.just(active));
        assertCode(() -> fixture.service.cancelByTaskId(
            fixture.correlation.taskId(), "cancelled").block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        AgentRuntimeNativeRunRecord failed = fixture.run(
            AgentRuntimeNativeRunStatus.FAILED, 2, 0, 0, null);
        when(fixture.repository.findRunsByTask(fixture.correlation.taskId()))
            .thenReturn(Flux.just(failed));
        assertCode(() -> fixture.service.cancelByTaskId(
            fixture.correlation.taskId(), "cancelled").block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        when(fixture.repository.completeRun(eq(fixture.correlation), any(), any(), any(), any()))
            .thenReturn(Mono.empty());
        when(fixture.repository.findRun(fixture.correlation.runId()))
            .thenReturn(Mono.just(cancelled));
        fixture.service.cancel(fixture.correlation, "cancelled").block();
        when(fixture.repository.findRun(fixture.correlation.runId())).thenReturn(Mono.empty());
        assertCode(() -> fixture.service.cancel(fixture.correlation, "cancelled").block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);
        when(fixture.repository.findRun(fixture.correlation.runId()))
            .thenReturn(Mono.just(failed));
        assertCode(() -> fixture.service.cancel(fixture.correlation, "cancelled").block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);
    }

    @Test
    void releasesRecoveryLeaseOnCancellation() {
        Fixture fixture = new Fixture(true);
        UUID lease = UUID.randomUUID();
        when(fixture.repository.releaseRecoveryLease(fixture.correlation.runId(), lease))
            .thenReturn(Mono.just(1L));
        StepVerifier.create(fixture.service.underRecoveryLease(
                fixture.correlation.runId(), lease, Mono.never()))
            .thenCancel()
            .verify();
        verify(fixture.repository).releaseRecoveryLease(fixture.correlation.runId(), lease);
    }

    @Test
    void validatesEveryImmutableRunAndToolReplayCoordinate() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeNativeRunRecord run = fixture.run(
            AgentRuntimeNativeRunStatus.RUNNING, 1, 0, 0, null);
        String seed = fixture.codec.encodeSeed(fixture.state);

        assertThat(invokeMono(fixture.service, "validateReplay",
            run, fixture.correlation, fixture.catalog, seed).block()).isEqualTo(run);
        for (AgentRuntimeNativeRunRecord mismatch : List.of(
            fixture.copyRun(run, UUID.randomUUID(), run.branchId(), run.turnId(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), UUID.randomUUID(), run.turnId(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), UUID.randomUUID(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), run.turnId(), UUID.randomUUID(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), run.turnId(), run.taskId(),
                CapabilityProfile.CHAT.name(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), run.turnId(), run.taskId(),
                run.capabilityProfile(), "changed-toolset", run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), run.turnId(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), "{\"changed\":true}"))) {
            assertCode(() -> invokeMono(fixture.service, "validateReplay",
                    mismatch, fixture.correlation, fixture.catalog, seed).block(),
                AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);
        }

        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "matchesRunCorrelation", run, fixture.correlation)).isTrue();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "matchesRunCorrelation", null, fixture.correlation)).isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "matchesRunCorrelation", run, null)).isFalse();
        for (AgentRuntimeNativeRunRecord mismatch : List.of(
            fixture.copyRun(run, UUID.randomUUID(), run.branchId(), run.turnId(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), UUID.randomUUID(), run.turnId(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), UUID.randomUUID(), run.taskId(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()),
            fixture.copyRun(run, run.sessionId(), run.branchId(), run.turnId(), UUID.randomUUID(),
                run.capabilityProfile(), run.toolsetFingerprint(), run.seedPayloadJson()))) {
            assertThat((boolean) ReflectionTestUtils.invokeMethod(
                fixture.service, "matchesRunCorrelation", mismatch, fixture.correlation)).isFalse();
        }

        AgentRuntimeDecision decision = fixture.decision();
        String decisionPayload = fixture.codec.encodeDecision(decision, 0);
        AgentRuntimeNativeEventRecord decisionEvent = fixture.copyEvent(
            fixture.event(AgentRuntimeNativeEventType.DECISION_PENDING, 2, UUID.randomUUID(), decisionPayload),
            decision.type().name(), AgentRuntimeActionSafety.PURE_READ, "key", null,
            decisionPayload, List.of());
        assertThat(invokeMono(fixture.service, "validateDecisionReplay", decisionEvent, decision,
            AgentRuntimeActionSafety.PURE_READ, "key", decisionPayload).block()).isEqualTo(decisionEvent);
        for (AgentRuntimeNativeEventRecord mismatch : List.of(
            fixture.copyEvent(decisionEvent, AgentRuntimeDecisionType.FINAL_ANSWER.name(),
                decisionEvent.actionSafety(), "key", null, decisionPayload, List.of()),
            fixture.copyEvent(decisionEvent, decisionEvent.decisionType(),
                AgentRuntimeActionSafety.SIDE_EFFECT, "key", null, decisionPayload, List.of()),
            fixture.copyEvent(decisionEvent, decisionEvent.decisionType(),
                decisionEvent.actionSafety(), "other-key", null, decisionPayload, List.of()),
            fixture.copyEvent(decisionEvent, decisionEvent.decisionType(),
                decisionEvent.actionSafety(), "key", null, "{\"other\":true}", List.of()))) {
            assertCode(() -> invokeMono(fixture.service, "validateDecisionReplay", mismatch, decision,
                    AgentRuntimeActionSafety.PURE_READ, "key", decisionPayload).block(),
                AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);
        }

        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
            "tool", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of());
        String observationPayload = fixture.codec.encodeObservation(observation, 0);
        AgentRuntimeNativeEventRecord observationEvent = fixture.copyEvent(
            fixture.event(AgentRuntimeNativeEventType.OBSERVATION_COMMITTED, 3,
                decisionEvent.toolCallId(), observationPayload),
            null, AgentRuntimeActionSafety.PURE_READ, null,
            AgentRuntimeObservation.Status.SUCCESS.name(), observationPayload, List.of(evidenceId));
        assertThat(invokeMono(fixture.service, "validateObservationReplay", observationEvent,
            observation, observationPayload, List.of(evidenceId)).block()).isEqualTo(observationEvent);
        for (AgentRuntimeNativeEventRecord mismatch : List.of(
            fixture.copyEvent(observationEvent, null, observationEvent.actionSafety(), null,
                AgentRuntimeObservation.Status.FAILURE.name(), observationPayload, List.of(evidenceId)),
            fixture.copyEvent(observationEvent, null, observationEvent.actionSafety(), null,
                observationEvent.outcomeStatus(), "{\"other\":true}", List.of(evidenceId)),
            fixture.copyEvent(observationEvent, null, observationEvent.actionSafety(), null,
                observationEvent.outcomeStatus(), observationPayload, List.of()))) {
            assertCode(() -> invokeMono(fixture.service, "validateObservationReplay", mismatch,
                    observation, observationPayload, List.of(evidenceId)).block(),
                AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);
        }
    }

    @Test
    void classifiesObservationAndRepositoryFailuresAtEveryBoundary() {
        Fixture fixture = new Fixture(true);
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.SUCCESS, Map.of()))
            .isNull();
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.FAILURE, Map.of()))
            .isEqualTo("CAPABILITY_FAILURE");
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.UNSUPPORTED, Map.of()))
            .isEqualTo("UNSUPPORTED_CAPABILITY");
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.PENDING_APPROVAL, Map.of()))
            .isNull();
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.FAILURE,
            Map.of("errorCode", " fallback "))).isEqualTo("fallback");
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.FAILURE,
            Map.of("failureCode", "   ", "errorCode", "ignored"))).isEqualTo("CAPABILITY_FAILURE");
        assertThat(observationFailureCode(fixture, AgentRuntimeObservation.Status.FAILURE,
            Map.of("failureCode", "x".repeat(100)))).hasSize(80);

        R2dbcException duplicate = mock(R2dbcException.class);
        when(duplicate.getSqlState()).thenReturn("23505");
        R2dbcException other = mock(R2dbcException.class);
        when(other.getSqlState()).thenReturn("40001");
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "isUniqueViolation", duplicate)).isTrue();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "isUniqueViolation", new RuntimeException(duplicate))).isTrue();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "isUniqueViolation", other)).isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            fixture.service, "isUniqueViolation", new RuntimeException())).isFalse();

        AgentRuntimeTranscriptException original = new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT, "conflict");
        assertThat((Throwable) ReflectionTestUtils.invokeMethod(
            fixture.service, "repositoryFailure", original)).isSameAs(original);
        assertThat((Throwable) ReflectionTestUtils.invokeMethod(
            fixture.service, "repositoryFailure", new IllegalStateException("database")))
            .isInstanceOfSatisfying(AgentRuntimeTranscriptException.class,
                error -> assertThat(error.code())
                    .isEqualTo(AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE));
    }

    @Test
    void plannerFailureCheckpointsCoverBothKindsAndExactReplayResolution() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
            "planner", AgentRuntimeObservation.Status.FAILURE, "repair", Map.of());
        String payload = fixture.codec.encodeObservation(observation, 2);
        AgentRuntimeNativeEventRecord provider = fixture.event(
            AgentRuntimeNativeEventType.PROVIDER_FAILURE_COMMITTED, 2, null, payload);
        AgentRuntimeNativeEventRecord repair = fixture.event(
            AgentRuntimeNativeEventType.PLANNER_REPAIR_COMMITTED, 3, null, payload);
        when(fixture.repository.appendPlannerRepair(any(), anyInt(), anyString(),
            anyString(), anyString(), anyString())).thenReturn(Mono.just(provider), Mono.just(repair));
        when(fixture.repository.findEvents(fixture.correlation.runId())).thenReturn(Flux.empty());

        assertThat(fixture.service.checkpointPlannerFailure(
            fixture.correlation, observation, 2, new AgentRuntimeProviderUsage(1, 2, "provider"), true
        ).block()).isEqualTo(observation);
        assertThat(fixture.service.checkpointPlannerFailure(
            fixture.correlation, observation, 2, null, false
        ).block()).isEqualTo(observation);

        when(fixture.repository.appendPlannerRepair(any(), anyInt(), anyString(),
            anyString(), anyString(), anyString())).thenReturn(Mono.empty());
        when(fixture.repository.findEvents(fixture.correlation.runId()))
            .thenReturn(Flux.just(provider));
        assertThat(fixture.service.checkpointPlannerFailure(
            fixture.correlation, observation, 2, null, true
        ).block()).isEqualTo(observation);

        when(fixture.repository.findEvents(fixture.correlation.runId()))
            .thenReturn(Flux.just(repair));
        assertCode(() -> fixture.service.checkpointPlannerFailure(
                fixture.correlation, observation, 2, null, true).block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        Fixture disabled = new Fixture(false);
        assertThat(disabled.service.checkpointPlannerFailure(
            disabled.correlation, observation, 0, null, false).block()).isEqualTo(observation);
    }

    @Test
    void terminalPersistenceValidatesMissingConflictingIdempotentAndExpiredLeaseOutcomes() {
        Fixture fixture = new Fixture(true);
        AgentRuntimeResult completed = new AgentRuntimeResult(
            "done", false, List.of(), List.of(), AgentRuntimeStatus.COMPLETED,
            java.util.List.of());
        when(fixture.repository.completeRunFenced(eq(fixture.correlation),
            eq(AgentRuntimeNativeRunStatus.COMPLETED), eq("done"), eq(null), anyString(), eq(null)))
            .thenReturn(Mono.empty());
        when(fixture.repository.findRun(fixture.correlation.runId())).thenReturn(Mono.empty());
        assertCode(() -> fixture.service.complete(fixture.correlation, completed).block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        AgentRuntimeNativeRunRecord same = fixture.run(
            AgentRuntimeNativeRunStatus.COMPLETED, 2, 0, 0, null);
        when(fixture.repository.findRun(fixture.correlation.runId())).thenReturn(Mono.just(same));
        assertThat(fixture.service.complete(fixture.correlation, completed).block()).isEqualTo(completed);

        AgentRuntimeNativeRunRecord different = fixture.run(
            AgentRuntimeNativeRunStatus.FAILED, 2, 0, 0, null);
        when(fixture.repository.findRun(fixture.correlation.runId())).thenReturn(Mono.just(different));
        assertCode(() -> fixture.service.complete(fixture.correlation, completed).block(),
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT);

        UUID lease = UUID.randomUUID();
        when(fixture.repository.completeRunFenced(eq(fixture.correlation),
            eq(AgentRuntimeNativeRunStatus.COMPLETED), eq("done"), eq(null), anyString(), eq(lease)))
            .thenReturn(Mono.empty());
        when(fixture.repository.releaseRecoveryLease(fixture.correlation.runId(), lease))
            .thenReturn(Mono.just(1L));
        assertCode(() -> fixture.service.underRecoveryLease(
                fixture.correlation.runId(), lease,
                fixture.service.complete(fixture.correlation, completed)).block(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);

        AgentRuntimeResult pending = new AgentRuntimeResult(
            "pending", true, List.of(), List.of(), AgentRuntimeStatus.PENDING_APPROVAL,
            java.util.List.of());
        assertCode(() -> invokeMono(fixture.service, "persistTerminal",
                fixture.correlation, pending, null).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
    }

    @Test
    void correlationAndSignedContextPacketStartupFailClosedAtEveryBoundary() {
        Fixture fixture = new Fixture(true);
        assertCode(() -> ReflectionTestUtils.invokeMethod(
                fixture.service, "requireRunCorrelation", (Object) null),
            AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED);
        AgentRuntimeState missingCorrelation = new AgentRuntimeState(
            fixture.state.request(), new AgentContext(Map.of()), fixture.catalog, List.of(), 0);
        assertCode(() -> ReflectionTestUtils.invokeMethod(
                fixture.service, "requireRunCorrelation", missingCorrelation),
            AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED);

        com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService packets =
            mock(com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(false);
        AgentRuntimeTranscriptService signed = new AgentRuntimeTranscriptService(
            fixture.repository, fixture.codec, fixture.properties, () -> NOW, packets);
        assertCode(() -> signed.begin(fixture.state).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);

        AgentRuntimeDecision terminal = new AgentRuntimeDecision(
            AgentRuntimeDecisionType.FINAL_ANSWER, null, Map.of(), "done");
        assertCode(() -> fixture.service.checkpointDecision(
                fixture.correlation.withNewToolCallId(), terminal, 0).block(),
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
    }

    @SuppressWarnings("unchecked")
    private static <T> Mono<T> invokeMono(Object target, String method, Object... arguments) {
        return (Mono<T>) ReflectionTestUtils.invokeMethod(target, method, arguments);
    }

    private static String observationFailureCode(
        Fixture fixture,
        AgentRuntimeObservation.Status status,
        Map<String, Object> details
    ) {
        return ReflectionTestUtils.invokeMethod(fixture.service, "observationFailureCode",
            new AgentRuntimeObservation("tool", status, "summary", details));
    }

    private static void assertCode(
        org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
        AgentRuntimeTranscriptFailureCode code
    ) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(AgentRuntimeTranscriptException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    private static final class Fixture {
        private final AgentRuntimeTranscriptRepository repository =
            mock(AgentRuntimeTranscriptRepository.class);
        private final AgentWorkflowProperties properties = new AgentWorkflowProperties();
        private final AgentRuntimeTranscriptCodec codec =
            new AgentRuntimeTranscriptCodec(new ObjectMapper());
        private final AgentRuntimeCorrelationIds correlation = correlation();
        private final AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
            1, CapabilityProfile.AGENT, NOW, List.of(), List.of());
        private final AgentRuntimeState state = state(correlation, catalog);
        private final AgentDurableContextPacketSnapshot durablePacket = new AgentDurableContextPacketSnapshot(
            "{}", "a".repeat(64), "test-key", AgentContextPacket.HARDENED_SCHEMA_VERSION,
            NOW.plusSeconds(300));
        private final AgentRuntimeTranscriptService service;

        private Fixture(boolean enabled) {
            properties.setNativeToolTranscriptEnabled(enabled);
            properties.setNativeToolTranscriptCleanupBatchSize(0);
            AgentContextPacketService packets = mock(AgentContextPacketService.class);
            AgentContextPacket packet = mock(AgentContextPacket.class);
            when(packets.enabled()).thenReturn(true);
            when(packets.issueForRecovery(any(AgentRuntimeState.class), anyString()))
                .thenReturn(Mono.just(packet));
            when(packets.durableSnapshot(packet)).thenReturn(durablePacket);
            service = new AgentRuntimeTranscriptService(repository, codec, properties, () -> NOW, packets);
        }

        private AgentRuntimeNativeRunRecord run(
            AgentRuntimeNativeRunStatus status,
            long nextSequence,
            int iteration,
            int agentCalls,
            UUID lease
        ) {
            String seed = codec.attachRecoveryPacket(codec.encodeSeed(state), durablePacket);
            return new AgentRuntimeNativeRunRecord(
                correlation.runId(), correlation.sessionId(), correlation.branchId(),
                correlation.turnId(), correlation.taskId(), status,
                catalog.profile().name(), catalog.toolsetFingerprint(), seed,
                codec.payloadFingerprint(seed), nextSequence, iteration, agentCalls,
                null, null, lease == null ? null : "worker", lease,
                lease == null ? null : NOW.plusSeconds(300), NOW.minusSeconds(600), NOW,
                status.terminal() ? NOW : null, 1);
        }

        private AgentRuntimeDecision decision() {
            return new AgentRuntimeDecision(AgentRuntimeDecisionType.SOURCE_SEARCH,
                "knowledge-index", Map.of("query", "release"), "find evidence");
        }

        private AgentRuntimeNativeEventRecord event(
            AgentRuntimeNativeEventType type,
            long sequence,
            UUID tool,
            String payload
        ) {
            AgentRuntimeActionSafety safety = type == AgentRuntimeNativeEventType.DECISION_PENDING
                || type == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
                ? AgentRuntimeActionSafety.PURE_READ : AgentRuntimeActionSafety.TERMINAL;
            return new AgentRuntimeNativeEventRecord(
                UUID.randomUUID(), correlation.runId(), correlation.sessionId(),
                correlation.branchId(), correlation.turnId(), correlation.taskId(), sequence,
                type, tool,
                type == AgentRuntimeNativeEventType.DECISION_PENDING
                    ? AgentRuntimeDecisionType.SOURCE_SEARCH.name() : null,
                safety,
                type == AgentRuntimeNativeEventType.DECISION_PENDING ? "key" : null,
                type == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED ? "SUCCESS" : null,
                null, payload, "hash", "{}", List.of(), NOW);
        }

        private AgentRuntimeNativeEventRecord copy(
            AgentRuntimeNativeEventRecord source,
            long sequence,
            UUID runId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId
        ) {
            return new AgentRuntimeNativeEventRecord(
                source.eventId(), runId, sessionId, branchId, turnId, taskId, sequence,
                source.eventType(), source.toolCallId(), source.decisionType(),
                source.actionSafety(), source.idempotencyKey(), source.outcomeStatus(),
                source.failureCode(), source.payloadJson(), source.payloadHash(),
                source.providerUsageJson(), source.evidenceIds(), source.createdAt());
        }

        private AgentRuntimeNativeRunRecord copyRun(
            AgentRuntimeNativeRunRecord source,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            String capabilityProfile,
            String toolsetFingerprint,
            String seedPayloadJson
        ) {
            return new AgentRuntimeNativeRunRecord(
                source.runId(), sessionId, branchId, turnId, taskId, source.status(),
                capabilityProfile, toolsetFingerprint, seedPayloadJson,
                codec.payloadFingerprint(seedPayloadJson), source.nextSequence(), source.iteration(),
                source.agentCallCount(), source.finalAnswer(), source.failureCode(), source.leaseOwner(),
                source.leaseToken(), source.leaseExpiresAt(), source.createdAt(), source.updatedAt(),
                source.terminalAt(), source.optimisticVersion());
        }

        private AgentRuntimeNativeEventRecord copyEvent(
            AgentRuntimeNativeEventRecord source,
            String decisionType,
            AgentRuntimeActionSafety actionSafety,
            String idempotencyKey,
            String outcomeStatus,
            String payloadJson,
            List<UUID> evidenceIds
        ) {
            return new AgentRuntimeNativeEventRecord(
                source.eventId(), source.runId(), source.sessionId(), source.branchId(),
                source.turnId(), source.taskId(), source.sequence(), source.eventType(),
                source.toolCallId(), decisionType, actionSafety, idempotencyKey, outcomeStatus,
                source.failureCode(), payloadJson, codec.payloadFingerprint(payloadJson),
                source.providerUsageJson(), evidenceIds, source.createdAt());
        }

        private void stub(
            AgentRuntimeNativeRunRecord run,
            List<AgentRuntimeNativeEventRecord> events
        ) {
            when(repository.findRun(run.runId())).thenReturn(Mono.just(run));
            when(repository.findEvents(run.runId())).thenReturn(Flux.fromIterable(events));
        }
    }

    private static AgentRuntimeState state(
        AgentRuntimeCorrelationIds correlation,
        AgentCapabilityCatalog catalog
    ) {
        UniversalRequest request = new UniversalRequest(
            "verify release", correlation.sessionId(), null, null,
            List.of(), null, null, List.of(), List.of(), List.of(), List.of(), null,
            InteractionMode.AGENT, correlation.turnId());
        return new AgentRuntimeState(
            request,
            new AgentContext(correlation.sessionId(), "trace-recovery",
                Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
            catalog, List.of(), 0);
    }

    private static AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
            new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())),
            new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
            new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()), null, null);
    }
}
