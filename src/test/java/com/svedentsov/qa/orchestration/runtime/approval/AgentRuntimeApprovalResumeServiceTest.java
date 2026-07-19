package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclProperties;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalResumeServiceTest {

    @Test
    void readForCurrentReviewerDeniesAnotherAssignedReviewer() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                mock(CapabilityExecutionEngine.class),
                mock(AgentRuntimeApprovalReentryService.class),
                new ObjectMapper(),
                signedPackets(),
                null
        );
        WorkflowAclProperties properties = new WorkflowAclProperties();
        WorkflowAclProperties.GrantRule rule = new WorkflowAclProperties.GrantRule();
        rule.setSubjects(List.of("bob"));
        rule.setPermissions(List.of("AGENT_RUNTIME_APPROVAL_REVIEW"));
        properties.setGrants(Map.of("bob-reviewer", rule));
        ReflectionTestUtils.setField(service, "workflowAclGrantResolver", new WorkflowAclGrantResolver(properties));
        UUID approvalId = UUID.randomUUID();
        PendingApproval approval = PendingApproval.builder()
                .id(approvalId.toString())
                .approver("alice")
                .status(ApprovalStatus.PENDING)
                .build();
        when(approvalService.get(approvalId)).thenReturn(Mono.just(approval));
        RequestIdentity bob = RequestIdentity.authenticated(
                "bob", "bob", List.of(), List.of("ORCHESTRATION_APPROVE"), List.of(), List.of()
        );

        StepVerifier.create(service.readForCurrentReviewer(approvalId)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, bob)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void approveAndExecuteRestoresResumeDecisionAndReturnsExecutionResult() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine executionEngine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalTerminalizationService terminalizationService = mock(
                AgentRuntimeApprovalTerminalizationService.class
        );
        RuntimeAdmissionExecutionGuard admissionGuard = mock(RuntimeAdmissionExecutionGuard.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                executionEngine,
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                terminalizationService
        );
        ReflectionTestUtils.setField(service, "admissionGuard", admissionGuard);
        UUID approvalId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        PendingApproval approved = approval(approvalId, taskId, sessionId);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "knowledge-ci-cd-pipeline",
                AgentRuntimeObservation.Status.SUCCESS,
                "Конвейер завершен после подтверждения.",
                Map.of("approvalSatisfied", true)
        );
        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        ArgumentCaptor<AgentRuntimeState> stateCaptor = ArgumentCaptor.forClass(AgentRuntimeState.class);

        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(approved));
        when(approvalService.approveRuntimeExactContext(
                approvalId, "reviewer-1", "Looks safe", approved.getContext()
        ))
                .thenReturn(Mono.just(approved));
        when(executionEngine.executeApproved(
                decisionCaptor.capture(),
                stateCaptor.capture(),
                eq(taskId),
                eq(approvalId.toString())
        )).thenReturn(Mono.just(execution));
        when(reentryService.publishApprovedResult(approved, execution)).thenReturn(Mono.empty());
        when(terminalizationService.terminalizeApproved(approved, execution)).thenReturn(Mono.empty());
        when(admissionGuard.acceptControl(RuntimeWorkClass.APPROVE)).thenReturn(Mono.empty());
        when(admissionGuard.execute(
                any(RuntimeAdmissionRequest.class),
                any(Function.class),
                any(BiFunction.class)
        )).thenAnswer(invocation -> {
            Function<Object, Mono<Object>> work = invocation.getArgument(1);
            BiFunction<Object, RuntimeAdmissionExecutionGuard.TerminalSignal<Object>, Mono<Void>> terminalizer =
                    invocation.getArgument(2);
            return work.apply(null).flatMap(value -> terminalizer.apply(
                            null,
                            new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
                                    RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE,
                                    value,
                                    null))
                    .thenReturn(value));
        });

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer-1", "Looks safe"))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(ApprovalStatus.APPROVED);
                    assertThat(result.execution()).isNotNull();
                    assertThat(result.execution().status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(result.execution().summary()).isEqualTo("Конвейер завершен после подтверждения.");
                })
                .verifyComplete();

        assertThat(decisionCaptor.getValue().type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
        assertThat(decisionCaptor.getValue().target()).isEqualTo("knowledge-ci-cd-pipeline");
        assertThat(decisionCaptor.getValue().arguments()).containsEntry("query", "run gated pipeline");
        assertThat(stateCaptor.getValue().request().sessionId()).isEqualTo(sessionId);
        assertThat(stateCaptor.getValue().request().modelName())
                .isEqualTo("gpt-oss:20b");
        assertThat(stateCaptor.getValue().context().payload())
                .containsEntry("parentExecutionId", "parent-exec-1")
                .containsEntry("childExecutionId", "child-exec-1")
                .containsEntry("agentRuntimeDelegated", true)
                .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointSource", "pending_approvals.context")
                .containsKey("sideEffectCheckpoint");
        assertThat(stateCaptor.getValue().catalog().deferrable()).extracting("name")
                .contains("knowledge-ci-cd-pipeline");
        InOrder ordered = inOrder(terminalizationService, reentryService);
        ordered.verify(terminalizationService).terminalizeApproved(approved, execution);
        ordered.verify(reentryService).publishApprovedResult(approved, execution);
        ArgumentCaptor<RuntimeAdmissionRequest> admissionRequest = ArgumentCaptor.forClass(
                RuntimeAdmissionRequest.class);
        verify(admissionGuard).acceptControl(RuntimeWorkClass.APPROVE);
        verify(admissionGuard).execute(
                admissionRequest.capture(),
                any(Function.class),
                any(BiFunction.class));
        assertThat(admissionRequest.getValue().workClass()).isEqualTo(RuntimeWorkClass.INTERACTIVE);
        assertThat(admissionRequest.getValue().workId()).isEqualTo(taskId);
        assertThat(admissionRequest.getValue().sessionId()).isEqualTo(sessionId);
    }

    @Test
    void signedPacketTamperFailsPreflightBeforeApprovalMutation() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine executionEngine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentContextPacketService contextPacketService = mock(AgentContextPacketService.class);
        when(contextPacketService.enabled()).thenReturn(true);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                executionEngine,
                reentryService,
                new ObjectMapper(),
                contextPacketService,
                null
        );
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = approval(approvalId, UUID.randomUUID(), UUID.randomUUID());
        pending.setStatus(ApprovalStatus.PENDING);

        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(contextPacketService.verifyApproval(
                nullable(Object.class),
                any(AgentRuntimeDecision.class),
                any(UUID.class),
                any(UUID.class),
                eq("gpt-oss:20b"),
                nullable(String.class),
                eq(approvalId)
        )).thenThrow(new AgentContextPacketException(
                AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE,
                "ContextPacket signature verification failed"
        ));

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer-1", "Looks safe"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentContextPacketException.class);
                    assertThat(((AgentContextPacketException) error).failureCode())
                            .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);
                })
                .verify();

        verify(approvalService, never()).approveRuntimeExactContext(any(), any(), any(), any());
        verify(executionEngine, never()).executeApproved(any(), any(), any(), anyString());
    }

    @Test
    void rejectTerminalizesDurableRuntimeBeforePublishingChatProjection() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine executionEngine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalTerminalizationService terminalizationService = mock(
                AgentRuntimeApprovalTerminalizationService.class
        );
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                executionEngine,
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                terminalizationService
        );
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = approval(approvalId, UUID.randomUUID(), UUID.randomUUID());
        pending.setStatus(ApprovalStatus.PENDING);
        PendingApproval rejected = approval(approvalId, UUID.randomUUID(), UUID.randomUUID());
        rejected.setStatus(ApprovalStatus.REJECTED);

        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(approvalService.reject(approvalId, "reviewer-1", "unsafe"))
                .thenReturn(Mono.just(rejected));
        when(terminalizationService.terminalizeRejected(rejected)).thenReturn(Mono.empty());
        when(reentryService.publishRejected(rejected)).thenReturn(Mono.empty());

        StepVerifier.create(service.rejectAndPublish(approvalId, "reviewer-1", "unsafe"))
                .expectNext(rejected)
                .verifyComplete();

        InOrder ordered = inOrder(terminalizationService, reentryService);
        ordered.verify(terminalizationService).terminalizeRejected(rejected);
        ordered.verify(reentryService).publishRejected(rejected);
    }

    @Test
    void approveAndExecutePreventsArgumentsFromOverridingResumeBoundaryPayload() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine executionEngine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                executionEngine,
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                null
        );
        UUID approvalId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        PendingApproval approved = maliciousApproval(approvalId, taskId, sessionId);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "knowledge-ci-cd-pipeline",
                AgentRuntimeObservation.Status.SUCCESS,
                "Подтвержденное действие выполнено.",
                Map.of("approvalSatisfied", true)
        );
        ArgumentCaptor<AgentRuntimeDecision> decisionCaptor = ArgumentCaptor.forClass(AgentRuntimeDecision.class);
        ArgumentCaptor<AgentRuntimeState> stateCaptor = ArgumentCaptor.forClass(AgentRuntimeState.class);

        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(approved));
        when(approvalService.approveRuntimeExactContext(
                approvalId, "reviewer-1", "Looks safe", approved.getContext()
        ))
                .thenReturn(Mono.just(approved));
        when(executionEngine.executeApproved(
                decisionCaptor.capture(),
                stateCaptor.capture(),
                eq(taskId),
                eq(approvalId.toString())
        )).thenReturn(Mono.just(execution));
        when(reentryService.publishApprovedResult(approved, execution)).thenReturn(Mono.empty());

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer-1", "Looks safe"))
                .expectNextCount(1)
                .verifyComplete();

        Map<String, Object> payload = stateCaptor.getValue().context().payload();
        assertThat(payload)
                .containsEntry("approvalId", approvalId.toString())
                .containsEntry("agentRuntimeApprovalResume", true)
                .containsEntry("approvedBy", "reviewer-1")
                .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointSource", "pending_approvals.context")
                .containsEntry("parentExecutionId", "parent-runtime-context")
                .containsEntry("childExecutionId", "child-runtime-context");
        assertThat(payload)
                .doesNotContainEntry("approvalId", "argument-approval")
                .doesNotContainEntry("approvedBy", "argument-user")
                .doesNotContainEntry("sideEffectCheckpointId", "argument-checkpoint")
                .doesNotContainEntry("parentExecutionId", "argument-parent");
        assertThat(decisionCaptor.getValue().arguments())
                .containsEntry("approvalId", "argument-approval")
                .containsEntry("parentExecutionId", "argument-parent");
    }

    @Test
    void approveAndExecuteRejectsMalformedResumeBeforeApprovalMutation() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        CapabilityExecutionEngine executionEngine = mock(CapabilityExecutionEngine.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                executionEngine,
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                null
        );
        UUID approvalId = UUID.randomUUID();
        PendingApproval approved = approvalWithMalformedResumeIds(approvalId);

        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(approved));

        StepVerifier.create(service.approveAndExecute(approvalId, "reviewer-1", "Looks safe"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("taskId")
                        .hasMessageContaining("UUID"))
                .verify();

        verify(approvalService, never()).approveRuntimeExactContext(any(), any(), any(), any());
        verify(executionEngine, never()).executeApproved(
                any(AgentRuntimeDecision.class),
                any(AgentRuntimeState.class),
                any(UUID.class),
                anyString()
        );
    }

    @Test
    void readForCurrentReviewerRequiresATrustedReviewerPermissionAndRespectsAssignment() {
        UUID approvalId = UUID.randomUUID();
        PendingApproval approval = PendingApproval.builder()
                .id(approvalId.toString())
                .approver("reviewer-1")
                .status(ApprovalStatus.PENDING)
                .build();

        AgentRuntimeApprovalService noIdentityApprovals = mock(AgentRuntimeApprovalService.class);
        WorkflowAclGrantResolver noIdentityResolver = mock(WorkflowAclGrantResolver.class);
        when(noIdentityApprovals.get(approvalId)).thenReturn(Mono.just(approval));
        when(noIdentityResolver.resolve(any())).thenReturn(reviewerGrant());
        AgentRuntimeApprovalResumeService noIdentity = reviewerService(noIdentityApprovals, noIdentityResolver);
        StepVerifier.create(noIdentity.readForCurrentReviewer(approvalId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AccessDeniedException.class)
                        .hasMessageContaining("Authenticated approval reviewer"))
                .verify();

        AgentRuntimeApprovalService noPermissionApprovals = mock(AgentRuntimeApprovalService.class);
        WorkflowAclGrantResolver noPermissionResolver = mock(WorkflowAclGrantResolver.class);
        when(noPermissionApprovals.get(approvalId)).thenReturn(Mono.just(approval));
        when(noPermissionResolver.resolve(any())).thenReturn(WorkflowAclGrant.empty());
        AgentRuntimeApprovalResumeService noPermission = reviewerService(noPermissionApprovals, noPermissionResolver);
        StepVerifier.create(noPermission.readForCurrentReviewer(approvalId)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, reviewer("reviewer-1"))))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(AccessDeniedException.class)
                        .hasMessageContaining("not allowed"))
                .verify();

        AgentRuntimeApprovalService allowedApprovals = mock(AgentRuntimeApprovalService.class);
        WorkflowAclGrantResolver allowedResolver = mock(WorkflowAclGrantResolver.class);
        when(allowedApprovals.get(approvalId)).thenReturn(Mono.just(approval));
        when(allowedResolver.resolve(any())).thenReturn(reviewerGrant());
        AgentRuntimeApprovalResumeService allowed = reviewerService(allowedApprovals, allowedResolver);
        StepVerifier.create(allowed.readForCurrentReviewer(approvalId)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, reviewer("reviewer-1"))))
                .expectNext(approval)
                .verifyComplete();
    }

    @Test
    void rejectWithAdmissionTerminalizesValueBeforePublishingTheProjection() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalTerminalizationService terminalizationService = mock(
                AgentRuntimeApprovalTerminalizationService.class
        );
        RuntimeAdmissionExecutionGuard admissionGuard = mock(RuntimeAdmissionExecutionGuard.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                mock(CapabilityExecutionEngine.class),
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                terminalizationService
        );
        ReflectionTestUtils.setField(service, "admissionGuard", admissionGuard);
        UUID approvalId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        PendingApproval pending = approval(approvalId, taskId, sessionId);
        pending.setStatus(ApprovalStatus.PENDING);
        PendingApproval rejected = approval(approvalId, taskId, sessionId);
        rejected.setStatus(ApprovalStatus.REJECTED);
        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(approvalService.reject(approvalId, "reviewer-1", "unsafe"))
                .thenReturn(Mono.just(rejected));
        when(admissionGuard.acceptControl(RuntimeWorkClass.CANCEL)).thenReturn(Mono.empty());
        when(terminalizationService.terminalizeRejected(rejected)).thenReturn(Mono.empty());
        when(reentryService.publishRejected(rejected)).thenReturn(Mono.empty());
        ArgumentCaptor<RuntimeAdmissionRequest> request = ArgumentCaptor.forClass(RuntimeAdmissionRequest.class);
        when(admissionGuard.execute(
                request.capture(), any(Function.class), any(BiFunction.class)
        )).thenAnswer(invocation -> {
            Function<Object, Mono<Object>> work = invocation.getArgument(1);
            BiFunction<Object, RuntimeAdmissionExecutionGuard.TerminalSignal<Object>, Mono<Void>> terminalizer =
                    invocation.getArgument(2);
            return work.apply(null).flatMap(value -> terminalizer.apply(
                    null,
                    new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
                            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE,
                            value,
                            null
                    )
            ).thenReturn(value));
        });

        StepVerifier.create(service.rejectAndPublish(approvalId, "reviewer-1", "unsafe"))
                .expectNext(rejected)
                .verifyComplete();

        assertThat(request.getValue().workClass()).isEqualTo(RuntimeWorkClass.INTERACTIVE);
        assertThat(request.getValue().workId()).isEqualTo(taskId);
        assertThat(request.getValue().sessionId()).isEqualTo(sessionId);
        InOrder ordered = inOrder(terminalizationService, reentryService);
        ordered.verify(terminalizationService).terminalizeRejected(rejected);
        ordered.verify(reentryService).publishRejected(rejected);
    }

    @Test
    void rejectedAdmissionCancellationAcknowledgesTheOriginalTaskWithoutPublishing() {
        AgentRuntimeApprovalService approvalService = mock(AgentRuntimeApprovalService.class);
        AgentRuntimeApprovalReentryService reentryService = mock(AgentRuntimeApprovalReentryService.class);
        AgentRuntimeApprovalTerminalizationService terminalizationService = mock(
                AgentRuntimeApprovalTerminalizationService.class
        );
        RuntimeAdmissionExecutionGuard admissionGuard = mock(RuntimeAdmissionExecutionGuard.class);
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                mock(CapabilityExecutionEngine.class),
                reentryService,
                new ObjectMapper(),
                signedPackets(),
                terminalizationService
        );
        ReflectionTestUtils.setField(service, "admissionGuard", admissionGuard);
        UUID approvalId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        PendingApproval pending = approval(approvalId, taskId, UUID.randomUUID());
        pending.setStatus(ApprovalStatus.PENDING);
        when(approvalService.readPendingRuntimeApproval(approvalId)).thenReturn(Mono.just(pending));
        when(approvalService.reject(approvalId, "reviewer-1", "unsafe"))
                .thenReturn(Mono.just(pending));
        when(admissionGuard.acceptControl(RuntimeWorkClass.CANCEL)).thenReturn(Mono.empty());
        when(terminalizationService.acknowledgeCancellation(taskId)).thenReturn(Mono.empty());
        when(admissionGuard.execute(
                any(RuntimeAdmissionRequest.class), any(Function.class), any(BiFunction.class)
        )).thenAnswer(invocation -> {
            BiFunction<Object, RuntimeAdmissionExecutionGuard.TerminalSignal<Object>, Mono<Void>> terminalizer =
                    invocation.getArgument(2);
            return terminalizer.apply(
                    null,
                    new RuntimeAdmissionExecutionGuard.TerminalSignal<>(
                            RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.ERROR,
                            null,
                            new CancellationException("cancelled")
                    )
            ).then(Mono.empty());
        });

        StepVerifier.create(service.rejectAndPublish(approvalId, "reviewer-1", "unsafe"))
                .verifyComplete();

        verify(terminalizationService).acknowledgeCancellation(taskId);
        verify(reentryService, never()).publishRejected(any());
    }

    private AgentRuntimeApprovalResumeService reviewerService(
            AgentRuntimeApprovalService approvalService,
            WorkflowAclGrantResolver resolver
    ) {
        AgentRuntimeApprovalResumeService service = new AgentRuntimeApprovalResumeService(
                approvalService,
                mock(CapabilityExecutionEngine.class),
                mock(AgentRuntimeApprovalReentryService.class),
                new ObjectMapper(),
                signedPackets(),
                null
        );
        ReflectionTestUtils.setField(service, "workflowAclGrantResolver", resolver);
        return service;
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

    private WorkflowAclGrant reviewerGrant() {
        return new WorkflowAclGrant(
                List.of("AGENT_RUNTIME_APPROVAL_REVIEW"),
                List.of(),
                List.of(),
                List.of("reviewer-grant")
        );
    }

    private RequestIdentity reviewer(String userId) {
        return RequestIdentity.authenticated(
                userId, userId, List.of(), List.of("ORCHESTRATION_APPROVE"), List.of(), List.of()
        );
    }

    private PendingApproval approval(UUID approvalId, UUID taskId, UUID sessionId) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .status(ApprovalStatus.APPROVED)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .approvedBy("reviewer-1")
                .approvedAt(now)
                .comment("Looks safe")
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
                            "modelName": "gpt-oss:20b",
                            "mode": "AGENT",
                            "runtimeContext": {
                              "parentExecutionId": "parent-exec-1",
                              "childExecutionId": "child-exec-1",
                              "agentRuntimeDelegated": true
                            }
                          }
                        }
                        """.formatted(taskId, sessionId))
                .build();
    }

    private PendingApproval approvalWithMalformedResumeIds(UUID approvalId) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .status(ApprovalStatus.APPROVED)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .approvedBy("reviewer-1")
                .approvedAt(now)
                .comment("Looks safe")
                .context("""
                        {
                          "source": "agent-runtime",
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
                            "taskId": "not-a-uuid",
                            "sessionId": "also-not-a-uuid",
                            "mode": "AGENT"
                          }
                        }
                        """)
                .build();
    }

    private PendingApproval maliciousApproval(UUID approvalId, UUID taskId, UUID sessionId) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .status(ApprovalStatus.APPROVED)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .approvedBy("reviewer-1")
                .approvedAt(now)
                .comment("Looks safe")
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
                            "arguments": {
                              "query": "run gated pipeline",
                              "approvalId": "argument-approval",
                              "agentRuntimeApprovalResume": false,
                              "approvedBy": "argument-user",
                              "sideEffectCheckpointId": "argument-checkpoint",
                              "sideEffectCheckpointPersisted": false,
                              "sideEffectCheckpointSource": "argument-context",
                              "parentExecutionId": "argument-parent"
                            },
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
                            "runtimeContext": {
                              "approvalId": "runtime-context-approval",
                              "agentRuntimeApprovalResume": false,
                              "approvedBy": "runtime-context-user",
                              "sideEffectCheckpointId": "runtime-context-checkpoint",
                              "parentExecutionId": "parent-runtime-context",
                              "childExecutionId": "child-runtime-context"
                            }
                          }
                        }
                        """.formatted(taskId, sessionId))
                .build();
    }
}
