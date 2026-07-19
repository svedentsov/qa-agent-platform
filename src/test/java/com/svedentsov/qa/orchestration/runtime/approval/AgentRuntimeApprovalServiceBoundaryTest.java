package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalServiceBoundaryTest {

    @Test
    void rejectsMissingIdentifiersAndUnknownApprovals() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID unknown = UUID.randomUUID();
        when(repository.findByIdAsUuid(unknown.toString())).thenReturn(Mono.empty());

        StepVerifier.create(service.get(null)).expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.readPendingRuntimeApproval(null))
                .expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.approve(null, "actor", "comment"))
                .expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.reject(null, "actor", "reason"))
                .expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(service.get(unknown))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains(unknown.toString()))
                .verify();
    }

    @Test
    void exactContextApprovalRejectsMissingChangedAndLostCas() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID id = UUID.randomUUID();
        PendingApproval pending = pending(id, ApprovalStatus.PENDING, Instant.now().plusSeconds(60));
        String exactContext = pending.getContext();

        StepVerifier.create(service.approveRuntimeExactContext(id, "reviewer", "ok", null))
                .expectError(IllegalArgumentException.class)
                .verify();

        when(repository.findByIdAsUuid(id.toString())).thenReturn(Mono.just(pending));
        StepVerifier.create(service.approveRuntimeExactContext(id, "reviewer", "ok", "changed"))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("context changed"))
                .verify();

        when(repository.approveRuntimeByUuidAndContext(
                any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        StepVerifier.create(service.approveRuntimeExactContext(id, "reviewer", "ok", exactContext))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("concurrent status or context"))
                .verify();
    }

    @Test
    void approveAndRejectFailClosedWhenConcurrentTransitionWins() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID id = UUID.randomUUID();
        PendingApproval pending = pending(id, ApprovalStatus.PENDING, Instant.now().plusSeconds(60));
        when(repository.findByIdAsUuid(id.toString())).thenReturn(Mono.just(pending));
        when(repository.approveByUuid(any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(repository.rejectByUuid(any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.approve(id, " ", "ok"))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("concurrent status"))
                .verify();
        StepVerifier.create(service.reject(id, null, " "))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("concurrent status"))
                .verify();

        verify(repository).approveByUuid(
                eq(id.toString()), eq(ApprovalStatus.APPROVED.name()),
                eq("agent-runtime-user"), any(Instant.class), eq("ok"));
        verify(repository).rejectByUuid(
                eq(id.toString()), eq(ApprovalStatus.REJECTED.name()),
                eq("agent-runtime-user"), any(Instant.class), any(String.class));
    }

    @Test
    void pendingReadHandlesClosedNullExpiryAndExpiredBoundaries() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID id = UUID.randomUUID();

        when(repository.findByIdAsUuid(id.toString()))
                .thenReturn(Mono.just(pending(id, ApprovalStatus.REJECTED, Instant.now().plusSeconds(60))));
        StepVerifier.create(service.readPendingRuntimeApproval(id))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("no longer pending"))
                .verify();

        when(repository.findByIdAsUuid(id.toString()))
                .thenReturn(Mono.just(pending(id, ApprovalStatus.PENDING, null)));
        StepVerifier.create(service.readPendingRuntimeApproval(id))
                .expectNextCount(1)
                .verifyComplete();

        when(repository.findByIdAsUuid(id.toString()))
                .thenReturn(Mono.just(pending(id, ApprovalStatus.PENDING, Instant.now().minusSeconds(1))));
        StepVerifier.create(service.readPendingRuntimeApproval(id))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("expired"))
                .verify();
    }

    @Test
    void lazyExpirationFallsBackToWinningRepositoryState() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID id = UUID.randomUUID();
        PendingApproval expiredPending = pending(id, ApprovalStatus.PENDING, Instant.now().minusSeconds(1));
        PendingApproval winner = pending(id, ApprovalStatus.APPROVED, Instant.now().minusSeconds(1));
        when(repository.findByIdAsUuid(id.toString()))
                .thenReturn(Mono.just(expiredPending), Mono.just(winner));
        when(repository.expirePendingByUuid(id.toString())).thenReturn(Mono.empty());

        StepVerifier.create(service.get(id))
                .assertNext(value -> assertThat(value.getStatus()).isEqualTo(ApprovalStatus.APPROVED))
                .verifyComplete();
    }

    @Test
    void createLabelsAgentDelegationAndGenericDecisionActions() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        AtomicReference<String> action = new AtomicReference<>();
        when(repository.insertRuntimeApproval(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    action.set(invocation.getArgument(1));
                    return Mono.just(PendingApproval.builder()
                            .id(invocation.getArgument(0))
                            .actionToApprove(invocation.getArgument(1))
                            .context(invocation.getArgument(3))
                            .status(ApprovalStatus.PENDING)
                            .createdAt(invocation.getArgument(5))
                            .expiresAt(invocation.getArgument(6))
                            .build());
                });

        List<AgentRuntimeDecision> decisions = List.of(
                AgentRuntimeDecision.callAgent("agent-a", Map.of(), "call"),
                AgentRuntimeDecision.delegateTask("agent-b", Map.of(), "delegate"),
                AgentRuntimeDecision.controlledStop("stop")
        );
        for (AgentRuntimeDecision decision : decisions) {
            StepVerifier.create(service.createPendingApproval(null, decision, null, null))
                    .expectNextCount(1)
                    .verifyComplete();
            assertThat(action.get()).endsWith(decision.target() == null
                    ? "неизвестная цель"
                    : decision.target());
        }
    }

    @Test
    void createHandlesNullDecisionAndGetHandlesNullExpiry() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        when(repository.insertRuntimeApproval(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> Mono.just(PendingApproval.builder()
                        .id(invocation.getArgument(0))
                        .actionToApprove(invocation.getArgument(1))
                        .context(invocation.getArgument(3))
                        .status(ApprovalStatus.PENDING)
                        .createdAt(invocation.getArgument(5))
                        .expiresAt(invocation.getArgument(6))
                        .build()));

        StepVerifier.create(service.createPendingApproval(null, null, null, null))
                .assertNext(value -> assertThat(value.getActionToApprove()).contains("неизвестная цель"))
                .verifyComplete();

        UUID id = UUID.randomUUID();
        when(repository.findByIdAsUuid(id.toString()))
                .thenReturn(Mono.just(pending(id, ApprovalStatus.PENDING, null)));
        StepVerifier.create(service.get(id)).expectNextCount(1).verifyComplete();
    }

    private AgentRuntimeApprovalService service(PendingApprovalRepository repository) {
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(true);
        when(packets.approvalCheckpointDigest(any())).thenReturn("a".repeat(64));
        when(packets.issueForApproval(any(), any(), any(), any(), anyString()))
                .thenReturn(Mono.just(mock(AgentContextPacket.class)));
        return new AgentRuntimeApprovalService(repository, new ObjectMapper(), packets);
    }

    private PendingApproval pending(UUID id, ApprovalStatus status, Instant expiresAt) {
        return PendingApproval.builder()
                .id(id.toString())
                .actionToApprove("CALL_AGENT agent")
                .context("{\"source\":\"agent-runtime\",\"sideEffectBlocked\":true}")
                .status(status)
                .createdAt(Instant.now().minusSeconds(10))
                .expiresAt(expiresAt)
                .build();
    }
}
