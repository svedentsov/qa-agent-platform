package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeRecoveryCoordinatorBoundaryTest {

    @Test
    void normalizesOwnersClassifiesFailuresAndRejectsAnUnfencedClaim() {
        Fixture fixture = new Fixture(null);
        assertThat((String) invoke(fixture.coordinator, "normalizedOwner", (Object) null))
            .isEqualTo("native-transcript-recovery");
        assertThat((String) invoke(fixture.coordinator, "normalizedOwner", "  "))
            .isEqualTo("native-transcript-recovery");
        assertThat((String) invoke(fixture.coordinator, "normalizedOwner", " worker "))
            .isEqualTo("worker");
        assertThat((String) invoke(fixture.coordinator, "normalizedOwner", "x".repeat(300)))
            .hasSize(255);

        AgentRuntimeTranscriptException transcriptFailure = new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT, "bad");
        assertThat((AgentRuntimeTranscriptFailureCode) invoke(
            fixture.coordinator, "failureCode", transcriptFailure))
            .isEqualTo(AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
        assertThat((AgentRuntimeTranscriptFailureCode) invoke(
            fixture.coordinator, "failureCode", new IllegalStateException("db")))
            .isEqualTo(AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE);

        UUID runId = UUID.randomUUID();
        AgentRuntimeNativeRunRecord unfenced = run(runId, null);
        when(fixture.transcript.claimRecovery(eq(runId), eq("native-transcript-recovery"), eq(fixture.lease)))
            .thenReturn(Mono.just(unfenced));
        StepVerifier.create(fixture.coordinator.recoverOne(runId, null))
            .expectErrorMatches(error -> error instanceof AgentRuntimeTranscriptException failure
                && failure.code() == AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE)
            .verify();
    }

    @Test
    void derivesAdmissionIsolationFromEnvelopeMapAndMissingContext() {
        Fixture fixture = new Fixture(mock(TaskLifecycleService.class));
        AgentRuntimeNativeRunRecord claimed = run(UUID.randomUUID(), fixture.lease);

        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
            claimed.sessionId(), "tester", "user-1", List.of(), List.of(),
            "tenant-a", null, List.of(), List.of(), null, CapabilityProfile.AGENT, "test");
        RuntimeAdmissionRequest fromEnvelope = admissionRequest(
            fixture, claimed, Map.of(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope));
        assertThat(fromEnvelope.tenantId()).isEqualTo("tenant-a");
        assertThat(fromEnvelope.principalId()).isEqualTo("user-1");

        RuntimeAdmissionRequest fromMap = admissionRequest(fixture, claimed, Map.of(
            AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
            Map.of("tenantId", " tenant-b ", "userId", " ", "username", " qa-user ")));
        assertThat(fromMap.tenantId()).isEqualTo("tenant-b");
        assertThat(fromMap.principalId()).isEqualTo("qa-user");

        RuntimeAdmissionRequest missing = admissionRequest(fixture, claimed, Map.of());
        assertThat(missing.tenantId()).isNull();
        assertThat(missing.principalId()).isNull();
        assertThat((String) invoke(fixture.coordinator, "text", (Object) null)).isNull();
        assertThat((String) invoke(fixture.coordinator, "text", " ")).isNull();
        assertThat((String) invoke(fixture.coordinator, "text", " value ")).isEqualTo("value");
        assertThat((String) invoke(fixture.coordinator, "firstText", (Object) new String[]{null, " ", " ok "}))
            .isEqualTo("ok");
        assertThat((String) invoke(fixture.coordinator, "firstText", (Object) new String[]{null, " "}))
            .isNull();
    }

    @Test
    void terminalizesValueCancellationFailureAndMissingLifecycleSignals() {
        TaskLifecycleService lifecycle = mock(TaskLifecycleService.class);
        Fixture fixture = new Fixture(lifecycle);
        AgentRuntimeNativeRunRecord claimed = run(UUID.randomUUID(), fixture.lease);
        AgentRuntimeResult value = AgentRuntimeResult.controlledAnswer("done", List.of());
        CancellationException cancelled = new CancellationException("cancelled");
        IllegalStateException failed = new IllegalStateException("failed");
        when(lifecycle.terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.CONTROLLED_STOP, null)).thenReturn(Mono.empty());
        when(lifecycle.terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.CANCELLED, cancelled)).thenReturn(Mono.empty());
        when(lifecycle.terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.FAILED, failed)).thenReturn(Mono.empty());

        terminalize(fixture, claimed, new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE, value, null)).block();
        terminalize(fixture, claimed, new RuntimeAdmissionExecutionGuard.TerminalSignal<AgentRuntimeResult>(
            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.ERROR, null, cancelled)).block();
        terminalize(fixture, claimed, new RuntimeAdmissionExecutionGuard.TerminalSignal<AgentRuntimeResult>(
            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.ERROR, null, failed)).block();

        verify(lifecycle).terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.CONTROLLED_STOP, null);
        verify(lifecycle).terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.CANCELLED, cancelled);
        verify(lifecycle).terminalizeRuntimeStatus(
            claimed.taskId(), AgentRuntimeStatus.FAILED, failed);

        Fixture missingLifecycle = new Fixture(null);
        StepVerifier.create(terminalize(missingLifecycle, claimed,
                new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
                    RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE, value, null)))
            .expectError(IllegalStateException.class)
            .verify();
    }

    private static RuntimeAdmissionRequest admissionRequest(
        Fixture fixture,
        AgentRuntimeNativeRunRecord claimed,
        Map<String, Object> payload
    ) {
        UniversalRequest request = new UniversalRequest(
            "resume", claimed.sessionId(), null, null, List.of(), null, null,
            List.of(), List.of(), List.of(), List.of(), null, InteractionMode.AGENT);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
            1, CapabilityProfile.AGENT, Instant.parse("2026-07-14T12:00:00Z"), List.of(), List.of());
        AgentRuntimeState state = new AgentRuntimeState(
            request, new AgentContext(claimed.sessionId(), "trace", payload), catalog, List.of(), 0);
        AgentRuntimeRecoverySnapshot snapshot = new AgentRuntimeRecoverySnapshot(
            claimed, state, 0, null, null, null, null);
        return invoke(fixture.coordinator, "recoveryAdmissionRequest", claimed, snapshot);
    }

    @SuppressWarnings("unchecked")
    private static Mono<Void> terminalize(
        Fixture fixture,
        AgentRuntimeNativeRunRecord claimed,
        RuntimeAdmissionExecutionGuard.TerminalSignal<AgentRuntimeResult> signal
    ) {
        return invoke(fixture.coordinator, "terminalizeRecoverySignal", claimed, signal);
    }

    @SuppressWarnings("unchecked")
    private static <T> T invoke(Object target, String method, Object... arguments) {
        return (T) ReflectionTestUtils.invokeMethod(target, method, arguments);
    }

    private static AgentRuntimeNativeRunRecord run(UUID runId, UUID leaseToken) {
        Instant now = Instant.parse("2026-07-14T12:00:00Z");
        return new AgentRuntimeNativeRunRecord(
            runId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            leaseToken == null ? AgentRuntimeNativeRunStatus.RUNNING : AgentRuntimeNativeRunStatus.RESUME_PENDING,
            "AGENT", "fingerprint", "{}", "hash", 1, 0, 0,
            null, null, leaseToken == null ? null : "worker", leaseToken,
            leaseToken == null ? null : now.plusSeconds(30), now, now, null, 1);
    }

    private static final class Fixture {
        private final AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        private final UUID lease = UUID.randomUUID();
        private final AgentRuntimeRecoveryCoordinator coordinator;

        private Fixture(TaskLifecycleService lifecycle) {
            coordinator = new AgentRuntimeRecoveryCoordinator(
                transcript,
                new AgentRuntimeTranscriptCodec(new ObjectMapper()),
                mock(AgentRuntimeCapabilitySnapshotProvider.class),
                mock(AgentRuntimeLoopPort.class),
                mock(AgentRuntimeTranscriptMetrics.class),
                null,
                lifecycle,
                ignored -> lease,
                mock(AgentContextPacketService.class),
                mock(WorkflowAclGrantResolver.class));
        }
    }
}
