package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTranscriptRecoveryHardeningTest {

    private static final Instant NOW = Instant.parse("2026-07-11T12:00:00Z");

    private AgentRuntimeTranscriptRepository repository;
    private AgentWorkflowProperties properties;
    private AgentRuntimeTranscriptService service;

    @BeforeEach
    void setUp() {
        repository = mock(AgentRuntimeTranscriptRepository.class);
        properties = new AgentWorkflowProperties();
        properties.setNativeToolTranscriptEnabled(true);
        properties.setNativeToolTranscriptRecoveryStaleSeconds(300);
        properties.setNativeToolTranscriptRecoveryLeaseSeconds(120);
        properties.setRuntimeMaxDurationSeconds(120);
        properties.setRuntimeTerminalPersistenceGraceMillis(5_000);
        OrchestrationTimeSource timeSource = () -> NOW;
        service = new AgentRuntimeTranscriptService(
            repository,
            new AgentRuntimeTranscriptCodec(new ObjectMapper()),
            properties,
            timeSource,
            mock(AgentContextPacketService.class)
        );
    }

    @Test
    void discoveryAndClaimUseDeterministicStaleWindowAndExecutionSizedLease() {
        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        AgentRuntimeNativeRunRecord claimed = run(runId, leaseToken);
        when(repository.findRecoverable(7, NOW.minusSeconds(300))).thenReturn(Flux.empty());
        when(repository.claimRecovery(
            runId,
            "worker-1",
            leaseToken,
            NOW.minusSeconds(300),
            NOW.plusSeconds(155)
        )).thenReturn(Mono.just(claimed));

        StepVerifier.create(service.findRecoverable(7)).verifyComplete();
        StepVerifier.create(service.claimRecovery(runId, "worker-1", leaseToken))
            .expectNext(claimed)
            .verifyComplete();
    }

    @Test
    void staleWindowCannotBeConfiguredBelowMaximumRecoveryExecutionWindow() {
        properties.setNativeToolTranscriptRecoveryStaleSeconds(1);
        when(repository.findRecoverable(1, NOW.minusSeconds(155))).thenReturn(Flux.empty());

        StepVerifier.create(service.findRecoverable(1)).verifyComplete();

        verify(repository).findRecoverable(1, NOW.minusSeconds(155));
    }

    @Test
    void exactTaskLookupDelegatesToDurableTranscriptRepository() {
        UUID taskId = UUID.randomUUID();
        AgentRuntimeNativeRunRecord record = run(UUID.randomUUID(), null);
        when(repository.findRunsByTask(taskId)).thenReturn(Flux.just(record));

        StepVerifier.create(service.findRunsByTask(taskId))
            .expectNext(record)
            .verifyComplete();
    }

    @Test
    void recoveryTokenIsHeldThroughTerminalCheckpointAndReleasedOnlyAfterWorkSettles() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID leaseToken = UUID.randomUUID();
        AgentRuntimeResult completed = result();
        AgentRuntimeNativeEventRecord terminal = terminal(correlation);
        when(repository.completeRunFenced(
            eq(correlation),
            eq(AgentRuntimeNativeRunStatus.COMPLETED),
            eq(completed.finalAnswer()),
            eq(null),
            any(String.class),
            eq(leaseToken)
        )).thenReturn(Mono.just(terminal));
        when(repository.releaseRecoveryLease(correlation.runId(), leaseToken)).thenReturn(Mono.just(0L));

        StepVerifier.create(service.underRecoveryLease(
                correlation.runId(), leaseToken, service.complete(correlation, completed)
            ))
            .expectNext(completed)
            .verifyComplete();

        InOrder ordered = inOrder(repository);
        ordered.verify(repository).completeRunFenced(
            eq(correlation),
            eq(AgentRuntimeNativeRunStatus.COMPLETED),
            eq(completed.finalAnswer()),
            eq(null),
            any(String.class),
            eq(leaseToken)
        );
        ordered.verify(repository).releaseRecoveryLease(correlation.runId(), leaseToken);
    }

    @Test
    void staleRecoveryTokenCannotReportSuccessfulTerminalization() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID staleToken = UUID.randomUUID();
        AgentRuntimeResult completed = result();
        when(repository.completeRunFenced(
            eq(correlation),
            eq(AgentRuntimeNativeRunStatus.COMPLETED),
            eq(completed.finalAnswer()),
            eq(null),
            any(String.class),
            eq(staleToken)
        )).thenReturn(Mono.empty());
        when(repository.releaseRecoveryLease(correlation.runId(), staleToken)).thenReturn(Mono.just(0L));

        StepVerifier.create(service.underRecoveryLease(
                correlation.runId(), staleToken, service.complete(correlation, completed)
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                assertThat(((AgentRuntimeTranscriptException) error).code())
                    .isEqualTo(AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE);
            })
            .verify();

        verify(repository, never()).findRun(correlation.runId());
        verify(repository).releaseRecoveryLease(correlation.runId(), staleToken);
    }

    private static AgentRuntimeResult result() {
        return new AgentRuntimeResult(
            "completed",
            false,
            List.of(),
            List.of(),
            AgentRuntimeStatus.COMPLETED,
            java.util.List.of()
        );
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

    private static AgentRuntimeNativeEventRecord terminal(AgentRuntimeCorrelationIds correlation) {
        return new AgentRuntimeNativeEventRecord(
            UUID.randomUUID(), correlation.runId(), correlation.sessionId(), correlation.branchId(),
            correlation.turnId(), correlation.taskId(), 2L,
            AgentRuntimeNativeEventType.RUN_TERMINAL, null, null,
            AgentRuntimeActionSafety.TERMINAL, null, AgentRuntimeStatus.COMPLETED.name(), null,
            "{}", "hash", "{}", List.of(), NOW
        );
    }

    private static AgentRuntimeNativeRunRecord run(UUID runId, UUID leaseToken) {
        return new AgentRuntimeNativeRunRecord(
            runId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            leaseToken == null ? AgentRuntimeNativeRunStatus.RUNNING : AgentRuntimeNativeRunStatus.RESUME_PENDING,
            "AGENT", "fingerprint", "{}", "hash", 1, 0, 0, null, null,
            leaseToken == null ? null : "worker-1", leaseToken,
            leaseToken == null ? null : NOW.plusSeconds(155), NOW.minusSeconds(600),
            NOW.minusSeconds(600), null, 1
        );
    }
}
