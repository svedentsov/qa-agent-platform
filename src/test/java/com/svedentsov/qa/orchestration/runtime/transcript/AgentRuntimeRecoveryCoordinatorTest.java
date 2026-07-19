package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeRecoveryCoordinatorTest {

    @Test
    void acceptedRecoveryReacquiresInteractiveAdmissionBeforeResume() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptCodec codec = mock(AgentRuntimeTranscriptCodec.class);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentRuntimeLoopPort loop = mock(AgentRuntimeLoopPort.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        RuntimeAdmissionExecutionGuard guard = mock(RuntimeAdmissionExecutionGuard.class);
        TaskLifecycleService terminal = mock(TaskLifecycleService.class);
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        WorkflowAclGrantResolver acl = mock(WorkflowAclGrantResolver.class);
        UUID leaseToken = UUID.fromString("91c463cf-996a-487f-a34d-24a7d12369de");
        AgentRuntimeRecoveryCoordinator coordinator = new AgentRuntimeRecoveryCoordinator(
                transcript, codec, snapshots, loop, metrics, guard, terminal,
                namespace -> {
                    assertThat(namespace).isEqualTo("agent-runtime-native-recovery-lease");
                    return leaseToken;
                }, packets, acl);
        UUID runId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "resume", null, null, null, null, null, null, null, null, null, null, null, null);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"), List.of(), List.of());
        AgentRuntimeNativeRunRecord claimed = run(runId, leaseToken);
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of(
                        AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
                        Map.of("tenantId", "tenant-a", "userId", "qa-1"))),
                catalog,
                List.of(),
                0);
        AgentRuntimeRecoverySnapshot recovery = new AgentRuntimeRecoverySnapshot(
                claimed, state, 0, null, null, null, null);
        signedRecoveryBoundary(codec, packets, claimed, state);
        AgentRuntimeResult result = AgentRuntimeResult.controlledAnswer("resumed", List.of());
        when(guard.acceptControl(RuntimeWorkClass.RESUME)).thenReturn(Mono.empty());
        when(guard.execute(any(RuntimeAdmissionRequest.class), any(Function.class), any(BiFunction.class)))
                .thenAnswer(invocation -> {
                    Function<Object, Mono<AgentRuntimeResult>> work = invocation.getArgument(1);
                    BiFunction<Object, RuntimeAdmissionExecutionGuard.TerminalSignal<AgentRuntimeResult>, Mono<Void>>
                            terminalizer = invocation.getArgument(2);
                    return work.apply(null).flatMap(value -> terminalizer.apply(
                                    null,
                                    new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
                                            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE,
                                            value,
                                            null))
                            .thenReturn(value));
                });
        when(transcript.claimRecovery(eq(runId), eq("worker-1"), eq(leaseToken))).thenReturn(Mono.just(claimed));
        when(codec.decodeRequest(claimed.seedPayloadJson())).thenReturn(request);
        when(snapshots.recovery(request, CapabilityProfile.AGENT)).thenReturn(catalog);
        when(transcript.reconstruct(runId, catalog)).thenReturn(Mono.just(recovery));
        when(transcript.resumeClaimed(runId, leaseToken)).thenReturn(Mono.just(claimed));
        when(transcript.underRecoveryLease(eq(runId), eq(leaseToken), any()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        when(loop.resume(eq(recovery), eq(claimed.taskId()), any())).thenReturn(Mono.just(result));
        when(terminal.terminalizeRuntimeStatus(
                claimed.taskId(), AgentRuntimeStatus.CONTROLLED_STOP, null))
                .thenReturn(Mono.empty());

        AgentRuntimeRecoveryOutcome outcome = coordinator.recoverOne(runId, "worker-1").block();

        assertThat(outcome.runtimeStatus()).isEqualTo(AgentRuntimeStatus.CONTROLLED_STOP);
        ArgumentCaptor<RuntimeAdmissionRequest> admissionRequest = ArgumentCaptor.forClass(
                RuntimeAdmissionRequest.class);
        verify(guard).acceptControl(RuntimeWorkClass.RESUME);
        verify(guard).execute(admissionRequest.capture(), any(Function.class), any(BiFunction.class));
        assertThat(admissionRequest.getValue().workClass()).isEqualTo(RuntimeWorkClass.INTERACTIVE);
        assertThat(admissionRequest.getValue().sessionId()).isEqualTo(claimed.sessionId());
        assertThat(admissionRequest.getValue().tenantId()).isEqualTo("tenant-a");
        verify(terminal).terminalizeRuntimeStatus(
                claimed.taskId(), AgentRuntimeStatus.CONTROLLED_STOP, null);
    }

    @Test
    void restartReconstructsSnapshotAndUsesSharedResumeProtocol() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptCodec codec = mock(AgentRuntimeTranscriptCodec.class);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentRuntimeLoopPort loop = mock(AgentRuntimeLoopPort.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        AgentRuntimeRecoveryCoordinator coordinator = new AgentRuntimeRecoveryCoordinator(
                transcript, codec, snapshots, loop, metrics, packets,
                mock(WorkflowAclGrantResolver.class));
        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "resume", null, null, null, null, null, null, null, null, null, null, null, null);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"), List.of(), List.of());
        AgentRuntimeNativeRunRecord claimed = run(runId, leaseToken);
        AgentRuntimeState state = new AgentRuntimeState(request, new AgentContext(Map.of()), catalog, List.of(), 0);
        AgentRuntimeRecoverySnapshot recovery = new AgentRuntimeRecoverySnapshot(
                claimed, state, 0, null, null, null, null);
        signedRecoveryBoundary(codec, packets, claimed, state);
        AgentRuntimeResult result = AgentRuntimeResult.controlledAnswer("resumed", List.of());

        when(transcript.claimRecovery(eq(runId), eq("worker-1"), any())).thenReturn(Mono.just(claimed));
        when(codec.decodeRequest(claimed.seedPayloadJson())).thenReturn(request);
        when(snapshots.recovery(request, CapabilityProfile.AGENT)).thenReturn(catalog);
        when(transcript.reconstruct(runId, catalog)).thenReturn(Mono.just(recovery));
        when(transcript.resumeClaimed(runId, leaseToken)).thenReturn(Mono.just(claimed));
        when(transcript.underRecoveryLease(eq(runId), eq(leaseToken), any()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        when(loop.resume(eq(recovery), eq(claimed.taskId()), any())).thenReturn(Mono.just(result));

        AgentRuntimeRecoveryOutcome outcome = coordinator.recoverOne(runId, "worker-1").block();

        assertThat(outcome.runtimeStatus()).isEqualTo(AgentRuntimeStatus.CONTROLLED_STOP);
        verify(snapshots).recovery(request, CapabilityProfile.AGENT);
        verify(loop).resume(eq(recovery), eq(claimed.taskId()), any());
        verify(loop, never()).run(any(), any(), any());
    }

    @Test
    void signedRecoveryFailsClosedWhenCurrentAclWasRevoked() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptCodec codec = mock(AgentRuntimeTranscriptCodec.class);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentRuntimeLoopPort loop = mock(AgentRuntimeLoopPort.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        WorkflowAclGrantResolver acl = mock(WorkflowAclGrantResolver.class);
        AgentRuntimeRecoveryCoordinator coordinator = new AgentRuntimeRecoveryCoordinator(
                transcript, codec, snapshots, loop, metrics, packets, acl);

        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimed = run(runId, leaseToken);
        UniversalRequest request = new UniversalRequest(
                "resume", null, null, null, null, null, null, null, null, null, null, null, null);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"), List.of(), List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request, new AgentContext(Map.of()), catalog, List.of(), 0);
        AgentRuntimeRecoverySnapshot recovery = new AgentRuntimeRecoverySnapshot(
                claimed, state, 0, null, null, null, null);
        AgentDurableContextPacketSnapshot durablePacket = mock(AgentDurableContextPacketSnapshot.class);
        AgentContextPacket packet = mock(AgentContextPacket.class);

        when(transcript.claimRecovery(eq(runId), eq("worker-1"), any())).thenReturn(Mono.just(claimed));
        when(transcript.underRecoveryLease(eq(runId), eq(leaseToken), any()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        when(codec.decodeRequest(claimed.seedPayloadJson())).thenReturn(request);
        when(snapshots.recovery(request, CapabilityProfile.AGENT)).thenReturn(catalog);
        when(transcript.reconstruct(runId, catalog)).thenReturn(Mono.just(recovery));
        when(codec.recoveryPacket(claimed.seedPayloadJson())).thenReturn(durablePacket);
        when(codec.recoverySeedDigest(claimed.seedPayloadJson())).thenReturn("a".repeat(64));
        when(packets.enabled()).thenReturn(true);
        when(packets.claimRecovery(
                durablePacket, claimed.runId(), claimed.taskId(), claimed.sessionId(), "a".repeat(64)))
                .thenReturn(Mono.just(packet));
        org.mockito.Mockito.doThrow(new AgentContextPacketException(
                AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED,
                "grant revoked"))
                .when(packets).revalidateCurrentAcl(packet, acl);

        StepVerifier.create(coordinator.recoverOne(runId, "worker-1"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AgentContextPacketException.class)
                        .hasMessageContaining("revoked"))
                .verify();
        verify(loop, never()).resume(any(), any(), any());
    }

    @Test
    void signedRecoveryNarrowsRebuiltCatalogToPacketCapabilityScope() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptCodec codec = mock(AgentRuntimeTranscriptCodec.class);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentRuntimeLoopPort loop = mock(AgentRuntimeLoopPort.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        WorkflowAclGrantResolver acl = mock(WorkflowAclGrantResolver.class);
        AgentRuntimeRecoveryCoordinator coordinator = new AgentRuntimeRecoveryCoordinator(
                transcript, codec, snapshots, loop, metrics, packets, acl);

        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimed = run(runId, leaseToken);
        UniversalRequest request = new UniversalRequest(
                "resume", null, null, null, null, null, null, null, null, null, null, null, null);
        AgentCapability allowed = new AgentCapability(
                "allowed-read", AgentCapabilityType.SYSTEM_AGENT, "allowed",
                CapabilityProfile.AGENT, true, false, false,
                CapabilityAvailability.available(), Map.of(), List.of());
        AgentCapability forbidden = new AgentCapability(
                "forbidden-write", AgentCapabilityType.SYSTEM_AGENT, "forbidden",
                CapabilityProfile.AGENT, true, true, false,
                CapabilityAvailability.available(), Map.of(), List.of());
        AgentCapabilityCatalog rebuiltCatalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"),
                List.of(allowed, forbidden), List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request, new AgentContext(Map.of()), rebuiltCatalog, List.of(), 0);
        AgentRuntimeRecoverySnapshot recovery = new AgentRuntimeRecoverySnapshot(
                claimed, state, 0, null, null, null, null);
        AgentDurableContextPacketSnapshot durablePacket = mock(AgentDurableContextPacketSnapshot.class);
        AgentContextPacket packet = mock(AgentContextPacket.class);
        AgentContext securedContext = new AgentContext(Map.of(
                AgentContextPacketService.CONTEXT_KEY, packet));
        AgentRuntimeResult result = AgentRuntimeResult.controlledAnswer("resumed", List.of());

        when(transcript.claimRecovery(eq(runId), eq("worker-1"), any())).thenReturn(Mono.just(claimed));
        when(transcript.underRecoveryLease(eq(runId), eq(leaseToken), any()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        when(codec.decodeRequest(claimed.seedPayloadJson())).thenReturn(request);
        when(snapshots.recovery(request, CapabilityProfile.AGENT)).thenReturn(rebuiltCatalog);
        when(transcript.reconstruct(runId, rebuiltCatalog)).thenReturn(Mono.just(recovery));
        when(codec.recoveryPacket(claimed.seedPayloadJson())).thenReturn(durablePacket);
        when(codec.recoverySeedDigest(claimed.seedPayloadJson())).thenReturn("a".repeat(64));
        when(packets.enabled()).thenReturn(true);
        when(packets.claimRecovery(
                durablePacket, claimed.runId(), claimed.taskId(), claimed.sessionId(), "a".repeat(64)))
                .thenReturn(Mono.just(packet));
        when(packet.capabilityScope()).thenReturn(List.of("allowed-read"));
        when(packets.attachToRecoveryContext(state.context(), packet)).thenReturn(securedContext);
        when(transcript.resumeClaimed(runId, leaseToken)).thenReturn(Mono.just(claimed));
        when(loop.resume(any(AgentRuntimeRecoverySnapshot.class), eq(claimed.taskId()), any()))
                .thenReturn(Mono.just(result));

        StepVerifier.create(coordinator.recoverOne(runId, "worker-1"))
                .assertNext(outcome -> assertThat(outcome.runtimeStatus())
                        .isEqualTo(AgentRuntimeStatus.CONTROLLED_STOP))
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeRecoverySnapshot> secured =
                ArgumentCaptor.forClass(AgentRuntimeRecoverySnapshot.class);
        verify(loop).resume(secured.capture(), eq(claimed.taskId()), any());
        assertThat(secured.getValue().state().catalog().allCapabilityNames())
                .containsExactly("allowed-read");
    }

    @Test
    void batchContinuesAfterSettledAndManualRecoveryFailures() {
        AgentRuntimeTranscriptService transcript = mock(AgentRuntimeTranscriptService.class);
        AgentRuntimeTranscriptCodec codec = mock(AgentRuntimeTranscriptCodec.class);
        AgentRuntimeCapabilitySnapshotProvider snapshots = mock(AgentRuntimeCapabilitySnapshotProvider.class);
        AgentRuntimeLoopPort loop = mock(AgentRuntimeLoopPort.class);
        AgentRuntimeTranscriptMetrics metrics = mock(AgentRuntimeTranscriptMetrics.class);
        AgentRuntimeRecoveryCoordinator coordinator = new AgentRuntimeRecoveryCoordinator(
            transcript, codec, snapshots, loop, metrics,
            mock(AgentContextPacketService.class), mock(WorkflowAclGrantResolver.class)
        );
        AgentRuntimeNativeRunRecord settled = run(UUID.randomUUID(), null);
        AgentRuntimeNativeRunRecord manualFailure = run(UUID.randomUUID(), null);
        AgentRuntimeNativeRunRecord remaining = run(UUID.randomUUID(), null);
        UUID manualLeaseToken = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimedManual = run(manualFailure.runId(), manualLeaseToken);
        when(transcript.findRecoverable(3)).thenReturn(Flux.just(settled, manualFailure, remaining));
        when(transcript.claimRecovery(eq(settled.runId()), eq("worker-1"), any()))
            .thenReturn(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "already settled"
            )));
        when(transcript.claimRecovery(eq(manualFailure.runId()), eq("worker-1"), any()))
            .thenReturn(Mono.just(claimedManual));
        when(transcript.underRecoveryLease(eq(manualFailure.runId()), eq(manualLeaseToken), any()))
            .thenAnswer(invocation -> invocation.getArgument(2));
        when(codec.decodeRequest(claimedManual.seedPayloadJson()))
            .thenThrow(new IllegalArgumentException("toolset cannot be reconstructed"));
        when(transcript.requireRecoveryAction(
            claimedManual, AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED
        ))
            .thenReturn(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "manual transition failed"
            )));
        when(transcript.claimRecovery(eq(remaining.runId()), eq("worker-1"), any()))
            .thenReturn(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "settled while manual recovery failed"
            )));

        List<AgentRuntimeRecoveryOutcome> outcomes = coordinator.recoverBatch("worker-1", 3)
            .collectList()
            .block();

        assertThat(outcomes).hasSize(3);
        assertThat(outcomes)
            .extracting(AgentRuntimeRecoveryOutcome::failureCode)
            .containsExactly(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE
            );
        verify(transcript).claimRecovery(eq(settled.runId()), eq("worker-1"), any());
        verify(transcript).claimRecovery(eq(manualFailure.runId()), eq("worker-1"), any());
        verify(transcript).claimRecovery(eq(remaining.runId()), eq("worker-1"), any());
    }

    private AgentRuntimeNativeRunRecord run(UUID runId, UUID leaseToken) {
        Instant now = Instant.parse("2026-07-11T00:00:00Z");
        return new AgentRuntimeNativeRunRecord(
                runId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                leaseToken == null ? AgentRuntimeNativeRunStatus.RUNNING : AgentRuntimeNativeRunStatus.RESUME_PENDING,
                "AGENT", "fingerprint", "{}", "hash",
                1, 0, 0, null, null, leaseToken == null ? null : "worker-1", leaseToken,
                leaseToken == null ? null : now.plusSeconds(30),
                now, now, null, 1
        );
    }

    private static void signedRecoveryBoundary(
            AgentRuntimeTranscriptCodec codec,
            AgentContextPacketService packets,
            AgentRuntimeNativeRunRecord claimed,
            AgentRuntimeState state
    ) {
        AgentDurableContextPacketSnapshot durablePacket = mock(AgentDurableContextPacketSnapshot.class);
        AgentContextPacket packet = mock(AgentContextPacket.class);
        when(codec.recoveryPacket(claimed.seedPayloadJson())).thenReturn(durablePacket);
        when(codec.recoverySeedDigest(claimed.seedPayloadJson())).thenReturn("a".repeat(64));
        when(packets.enabled()).thenReturn(true);
        when(packets.claimRecovery(
                durablePacket, claimed.runId(), claimed.taskId(), claimed.sessionId(), "a".repeat(64)))
                .thenReturn(Mono.just(packet));
        when(packets.attachToRecoveryContext(state.context(), packet)).thenReturn(state.context());
    }
}
