package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.execution.AgentRuntimeAuthorizationGuard;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeFingerprintService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalResumeAdvancedSecurityTest {

    private static final Instant NOW = Instant.parse("2026-07-12T12:00:00Z");

    @Test
    void currentAuthorizationGuardCanStopAChangedPipelineBeforeApprovalMutation() {
        AgentRuntimeApprovalService approvals = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeAuthorizationGuard guard = mock(AgentRuntimeAuthorizationGuard.class);
        AgentRuntimeApprovalResumeService service = service(approvals, engine, guard, null, null);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pending(approvalId);
        when(approvals.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(guard.denyPipeline(eq("knowledge-ci-cd-pipeline"), any(), any()))
                .thenReturn(Optional.of("Pipeline policy changed after approval."));

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer", "approved"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AccessDeniedException.class)
                        .hasMessageContaining("policy changed"))
                .verify();

        verify(approvals, never()).approveRuntimeExactContext(any(), anyString(), anyString(), anyString());
    }

    @Test
    void runtimeModeBindingIsRequiredWhenTheCurrentModeRegistryIsEnabled() {
        AgentRuntimeApprovalService approvals = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalResumeService service = service(
                approvals,
                engine,
                null,
                mock(AgentRuntimeModeRegistry.class),
                mock(AgentRuntimeModeFingerprintService.class)
        );
        UUID approvalId = UUID.randomUUID();
        when(approvals.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending(approvalId)));

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer", "approved"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("server-owned runtime-mode binding"))
                .verify();

        verify(approvals, never()).approveRuntimeExactContext(any(), anyString(), anyString(), anyString());
    }

    @Test
    void storedExecutionPrincipalIsMandatoryWhenWorkflowAclIsConfigured() {
        AgentRuntimeApprovalService approvals = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        WorkflowAclGrantResolver resolver = mock(WorkflowAclGrantResolver.class);
        WorkflowAclGrant reviewerGrant = new WorkflowAclGrant(
                List.of("AGENT_RUNTIME_APPROVAL_REVIEW"), List.of(), List.of(), List.of("reviewer-grant")
        );
        when(resolver.resolve(any())).thenReturn(reviewerGrant);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvals,
                engine,
                mock(AgentRuntimeApprovalReentryService.class),
                new ObjectMapper(),
                signedPackets(),
                null,
                resolver,
                null,
                null,
                null,
                null,
                fixedClock(),
                idSource()
        );
        UUID approvalId = UUID.randomUUID();
        when(approvals.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending(approvalId)));
        RequestIdentity reviewer = RequestIdentity.authenticated(
                "reviewer", "reviewer", List.of(), List.of("ORCHESTRATION_APPROVE"), List.of(), List.of()
        );

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer", "approved")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, reviewer)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AccessDeniedException.class)
                        .hasMessageContaining("original execution principal"))
                .verify();

        verify(approvals, never()).approveRuntimeExactContext(any(), anyString(), anyString(), anyString());
    }

    @Test
    void executionFailureBecomesVisibleFailureResultAndIsPublished() {
        AgentRuntimeApprovalService approvals = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine engine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentry = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvals, engine, reentry, new ObjectMapper(), signedPackets(), null
        );
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pending(approvalId);
        PendingApproval approved = pending(approvalId);
        approved.setStatus(ApprovalStatus.APPROVED);
        approved.setApprovedBy("reviewer");
        when(approvals.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(approvals.approveRuntimeExactContext(approvalId, "reviewer", "approved", pending.getContext()))
                .thenReturn(Mono.just(approved));
        when(engine.executeApproved(any(), any(), any(), eq(approvalId.toString())))
                .thenReturn(Mono.error(new IllegalStateException("executor unavailable")));
        when(reentry.publishApprovedResult(eq(approved), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer", "approved"))
                .assertNext(result -> {
                    assertThat(result.execution().status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(result.execution().details())
                            .containsEntry("approvalExecutionFailed", true)
                            .containsEntry("errorType", "IllegalStateException");
                })
                .verifyComplete();

        verify(reentry).publishApprovedResult(eq(approved), any());
    }

    private static AgentRuntimeApprovalResumeService service(
            AgentRuntimeApprovalService approvals,
            CapabilityExecutionEngine engine,
            AgentRuntimeAuthorizationGuard guard,
            AgentRuntimeModeRegistry registry,
            AgentRuntimeModeFingerprintService fingerprintService
    ) {
        return new AgentRuntimeApprovalResumeService(
                approvals,
                engine,
                mock(AgentRuntimeApprovalReentryService.class),
                new ObjectMapper(),
                signedPackets(),
                null,
                null,
                guard,
                registry,
                fingerprintService,
                null,
                fixedClock(),
                idSource()
        );
    }

    private static OrchestrationTimeSource fixedClock() {
        return () -> NOW;
    }

    private static AgentContextPacketService signedPackets() {
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        AgentContextPacket packet = mock(AgentContextPacket.class);
        when(packet.decisionDigest()).thenReturn("a".repeat(64));
        when(packets.enabled()).thenReturn(true);
        when(packets.approvalCheckpointDigest(any())).thenReturn("b".repeat(64));
        when(packets.verifyApproval(
                nullable(Object.class),
                any(AgentRuntimeDecision.class),
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                anyString(),
                any(UUID.class)
        )).thenReturn(packet);
        when(packets.claimApproval(
                eq(packet), any(UUID.class), nullable(UUID.class), anyString()
        )).thenReturn(Mono.just(packet));
        when(packets.attachToApprovalResumePayload(any(), eq(packet)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return packets;
    }

    private static OrchestrationIdSource idSource() {
        return namespace -> UUID.nameUUIDFromBytes(namespace.getBytes());
    }

    private static PendingApproval pending(UUID approvalId) {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .status(ApprovalStatus.PENDING)
                .createdAt(NOW)
                .expiresAt(NOW.plusSeconds(3600))
                .context("""
                        {
                          "source": "agent-runtime",
                          "sideEffectBlocked": true,
                          "sideEffectCheckpoint": {
                            "checkpointId": "checkpoint-1",
                            "checkpointType": "pre_side_effect",
                            "storage": "pending_approvals.context",
                            "persistedBeforeMutation": true,
                            "payloadRedacted": true
                          },
                          "resume": {
                            "decisionType": "CALL_PIPELINE",
                            "target": "knowledge-ci-cd-pipeline",
                            "arguments": {"query": "run gated pipeline"},
                            "rationale": "approved",
                            "capabilityName": "knowledge-ci-cd-pipeline",
                            "capabilityType": "PIPELINE",
                            "profile": "AGENT",
                            "deferrable": true,
                            "requiresApproval": true,
                            "sideEffectCheckpoint": {
                              "checkpointId": "checkpoint-1",
                              "checkpointType": "pre_side_effect",
                              "storage": "pending_approvals.context",
                              "persistedBeforeMutation": true,
                              "payloadRedacted": true
                            },
                            "taskId": "%s",
                            "sessionId": "%s",
                            "mode": "AGENT",
                            "runtimeContext": {}
                          }
                        }
                        """.formatted(taskId, sessionId))
                .build();
    }
}
