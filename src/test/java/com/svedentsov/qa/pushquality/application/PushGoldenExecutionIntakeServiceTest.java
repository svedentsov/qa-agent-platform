package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PushGoldenExecutionIntakeServiceTest {
    private final UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), run = UUID.randomUUID(), attempt = UUID.randomUUID();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushGoldenExecutionIntakePreparationService preparation = mock(PushGoldenExecutionIntakePreparationService.class);
    private final PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
    private final PushGoldenExecutionCandidatePort candidates = mock(PushGoldenExecutionCandidatePort.class);
    private final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
    private PushGoldenExecutionIntakeService service;
    private PushGoldenExecutionIntakePreparationService.Preparation prepared;
    private PushGoldenExecutionIntakeService.Request request;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("actor", java.util.Optional.ofNullable("actor"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        var content = new PushGoldenExecutionSourceSelector.PrivateSource("safe title", "safe body", null, null, null, "a".repeat(64));
        var source = new PushEvaluatorAttemptExchangeBindingPort.Selection(project, "TEST_RULE", UUID.randomUUID(), run, attempt, "member", UUID.randomUUID(), UUID.randomUUID(), 1);
        prepared = new PushGoldenExecutionIntakePreparationService.Preparation(dataset, 2, source, Instant.now().plusSeconds(120),
            new PushGoldenExecutionSourcePreparation.PreparedSource(content, "b".repeat(64), "c".repeat(64), true));
        when(preparation.profile(project, "TEST_RULE", run, attempt, "member", dataset)).thenReturn(Mono.just(prepared));
        when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(mock(ReactiveTransaction.class)));
        when(manager.commit(any())).thenReturn(Mono.empty());
        when(manager.rollback(any())).thenReturn(Mono.empty());
        when(artifacts.storeGoldenExecutionCandidate(eq(project), eq(dataset), any(), any())).thenAnswer(call ->
            Mono.just(new PushEvaluationPorts.StoredArtifact("pushquality://projects/" + project + "/golden-datasets/" + dataset + "/execution-candidates/" + call.getArgument(2), "e".repeat(64), 100)));
        when(candidates.createOrFindAtRevision(any(), eq(2L))).thenAnswer(call -> {
            PushGoldenExecutionCandidatePort.Command command = call.getArgument(0);
            return Mono.just(new PushGoldenExecutionCandidatePort.Receipt(command.id(), project, dataset, "PENDING_REVIEW", 1, false));
        });
        service = new PushGoldenExecutionIntakeService(projects, preparation, artifacts, candidates, manager);
        request = new PushGoldenExecutionIntakeService.Request(project, "TEST_RULE", null, run, attempt, "member", dataset,
            prepared.confirmationDigest(), PushGoldenExecutionIntakeService.ExpectedResult.FAIL, " a@example.test token=synthetic-only +1-202-555-0147 192.0.2.1\r\n");
    }

    @Test
    void persistsOriginalAuthorEnvelopeAndGuardedMetadata() throws Exception {
        var result = service.create(request).block();
        assertThat(result.candidate().status()).isEqualTo("PENDING_REVIEW");
        assertThat(result.cleanupPending()).isFalse();
        var bytes = org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).storeGoldenExecutionCandidate(eq(project), eq(dataset), any(), bytes.capture());
        var envelope = new com.fasterxml.jackson.databind.ObjectMapper().readTree(bytes.getValue());
        assertThat(envelope.path("authorOnly").path("rationale").asText()).isEqualTo(request.rationale());
        assertThat(envelope.path("authorOnly").path("proposedExpectedResult").asText()).isEqualTo("FAIL");
        assertThat(envelope.path("controlEligible").asBoolean()).isFalse();
        var artifactHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.getValue()));
        var blind = PushGoldenExecutionBlindInput.decode(bytes.getValue(), artifactHash);
        assertThat(blind.title()).isEqualTo("safe title");
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(blind))
            .doesNotContain("FAIL", request.rationale(), "sourceContentHash", "authorOnly");
        verify(candidates).createOrFindAtRevision(any(), eq(2L));
        verify(manager).commit(any());
        verify(artifacts, never()).deleteUnreferencedGoldenExecutionCandidate(any(), any(), any(), any());
    }

    @Test
    void staleConfirmationStopsBeforeArtifactWrite() {
        when(preparation.profile(project, "TEST_RULE", run, attempt, "member", dataset)).thenReturn(Mono.just(
            new PushGoldenExecutionIntakePreparationService.Preparation(dataset, 3, prepared.source(), prepared.expiresAt(), prepared.prepared())));
        assertThatThrownBy(() -> service.create(request).block()).hasMessageContaining("GOLDEN_INTAKE_CONFIRMATION_CHANGED");
        verifyNoInteractions(artifacts, candidates);
    }

    @Test
    void uncertainDatabaseFailureNeverDeletesPossiblyCommittedArtifact() {
        when(candidates.createOrFindAtRevision(any(), anyLong())).thenReturn(Mono.error(new IllegalStateException("db unavailable")));
        assertThatThrownBy(() -> service.create(request).block()).hasMessage("db unavailable");
        verify(artifacts, never()).deleteUnreferencedGoldenExecutionCandidate(any(), any(), any(), any());
        verify(manager).rollback(any());
    }

    @Test
    void duplicateCleansOnlyNewArtifactAfterCommitAndReportsCleanupFailure() {
        var existing = new PushGoldenExecutionCandidatePort.Receipt(UUID.randomUUID(), project, dataset, "PENDING_REVIEW", 1, true);
        when(candidates.createOrFindAtRevision(any(), anyLong())).thenReturn(Mono.just(existing));
        when(artifacts.deleteUnreferencedGoldenExecutionCandidate(eq(project), eq(dataset), any(), any())).thenReturn(Mono.error(new IllegalStateException("cleanup unavailable")));
        var result = service.create(request).block();
        assertThat(result.candidate()).isEqualTo(existing);
        assertThat(result.cleanupPending()).isTrue();
        var order = inOrder(manager, artifacts);
        order.verify(manager).getReactiveTransaction(any());
        order.verify(artifacts).storeGoldenExecutionCandidate(eq(project), eq(dataset), any(), any());
        order.verify(manager).commit(any());
        order.verify(artifacts).deleteUnreferencedGoldenExecutionCandidate(eq(project), eq(dataset), any(), any());
    }

    @Test
    void uncertainCommitDoesNotStartDuplicateCleanup() {
        var existing = new PushGoldenExecutionCandidatePort.Receipt(UUID.randomUUID(), project, dataset, "PENDING_REVIEW", 1, true);
        when(candidates.createOrFindAtRevision(any(), anyLong())).thenReturn(Mono.just(existing));
        when(manager.commit(any())).thenReturn(Mono.error(new IllegalStateException("commit outcome unknown")));
        assertThatThrownBy(() -> service.create(request).block()).hasMessage("commit outcome unknown");
        verify(artifacts, never()).deleteUnreferencedGoldenExecutionCandidate(any(), any(), any(), any());
    }

    @Test
    void knownRepositoryConflictsAreTypedButUnknownFailuresRemainFailures() {
        when(candidates.createOrFindAtRevision(any(), anyLong())).thenReturn(
            Mono.error(new IllegalStateException("GOLDEN_CANDIDATE_TARGET_NOT_FOUND")));
        assertThatThrownBy(() -> service.create(request).block()).isInstanceOfSatisfying(PushQualityFailure.class, error -> {
            assertThat(error.kind()).isEqualTo(PushQualityFailure.FailureKind.CONFLICT);
            assertThat(error.code()).isEqualTo("GOLDEN_CANDIDATE_TARGET_NOT_FOUND");
        });
        verify(artifacts, never()).deleteUnreferencedGoldenExecutionCandidate(any(), any(), any(), any());
    }
}
