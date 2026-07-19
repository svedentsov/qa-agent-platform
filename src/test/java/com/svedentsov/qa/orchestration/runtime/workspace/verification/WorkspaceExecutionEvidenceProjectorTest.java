package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceExecutionEvidenceProjectorTest {

    @Test
    void projectsEveryReceiptWithStableIdentityAndExactIdempotencyKey() {
        WorkspaceExecutionReceiptQuery query = mock(WorkspaceExecutionReceiptQuery.class);
        WorkspaceVerificationRepository repository = mock(WorkspaceVerificationRepository.class);
        UUID runId = UUID.randomUUID();
        UUID receiptA = UUID.randomUUID();
        UUID receiptB = UUID.randomUUID();
        when(query.findReceipts(runId)).thenReturn(Flux.just(
                new WorkspaceExecutionReceiptQuery.ReceiptReference(receiptA, "qa.requirements.analyze"),
                new WorkspaceExecutionReceiptQuery.ReceiptReference(receiptB, "qa.tests.draft")));
        when(repository.acceptEvidence(any())).thenAnswer(invocation -> {
            WorkspaceVerificationCommands.AcceptExecutionEvidence command = invocation.getArgument(0);
            return Mono.just(evidence(command));
        });
        when(repository.recordVerifiedCheck(any())).thenReturn(Mono.just(mock(WorkspaceCheck.class)));
        WorkspaceExecutionEvidenceProjector projector =
                new WorkspaceExecutionEvidenceProjector(query, repository);

        StepVerifier.create(projector.projectRun(runId))
                .expectNext(2)
                .verifyComplete();

        verify(repository).acceptEvidence(new WorkspaceVerificationCommands.AcceptExecutionEvidence(
                WorkspaceExecutionEvidenceProjector.stableEvidenceId(receiptA), receiptA,
                EvidenceKind.CHECK, "workspace-evidence:" + receiptA));
        verify(repository).acceptEvidence(new WorkspaceVerificationCommands.AcceptExecutionEvidence(
                WorkspaceExecutionEvidenceProjector.stableEvidenceId(receiptB), receiptB,
                EvidenceKind.CHECK, "workspace-evidence:" + receiptB));
        verify(repository).recordVerifiedCheck(new WorkspaceVerificationCommands.RecordVerifiedCheck(
                WorkspaceExecutionEvidenceProjector.stableCheckId(receiptA),
                WorkspaceExecutionEvidenceProjector.stableEvidenceId(receiptA),
                "qa.requirements.analyze", "Проверенный результат шага рабочего маршрута",
                "workspace-check:" + receiptA));
        verify(repository).recordVerifiedCheck(new WorkspaceVerificationCommands.RecordVerifiedCheck(
                WorkspaceExecutionEvidenceProjector.stableCheckId(receiptB),
                WorkspaceExecutionEvidenceProjector.stableEvidenceId(receiptB),
                "qa.tests.draft", "Проверенный результат шага рабочего маршрута",
                "workspace-check:" + receiptB));
    }

    @Test
    void emptyOrUnverifiedReceiptSetBlocksWorkspaceCompletion() {
        WorkspaceExecutionReceiptQuery query = mock(WorkspaceExecutionReceiptQuery.class);
        WorkspaceVerificationRepository repository = mock(WorkspaceVerificationRepository.class);
        UUID runId = UUID.randomUUID();
        when(query.findReceipts(runId)).thenReturn(Flux.empty());
        WorkspaceExecutionEvidenceProjector projector =
                new WorkspaceExecutionEvidenceProjector(query, repository);

        StepVerifier.create(projector.projectRun(runId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(WorkspaceVerificationException.class)
                        .hasMessageContaining("квитанций"))
                .verify();
    }

    private EvidenceReceipt evidence(WorkspaceVerificationCommands.AcceptExecutionEvidence command) {
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        return new EvidenceReceipt(
                command.evidenceReceiptId(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "worker", 1, command.executionReceiptId(), command.kind(),
                EvidenceOrigin.EXECUTION_RECEIPT, EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED,
                "a".repeat(64), "b".repeat(64), now, now, now);
    }
}
