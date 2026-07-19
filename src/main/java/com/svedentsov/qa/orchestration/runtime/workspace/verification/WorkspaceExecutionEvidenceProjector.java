package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Reliably creates verifier-owned evidence for every terminal receipt of a workspace run. */
@Service
public final class WorkspaceExecutionEvidenceProjector {

    private final WorkspaceExecutionReceiptQuery receiptQuery;
    private final WorkspaceVerificationRepository verificationRepository;

    public WorkspaceExecutionEvidenceProjector(
            WorkspaceExecutionReceiptQuery receiptQuery,
            WorkspaceVerificationRepository verificationRepository
    ) {
        this.receiptQuery = Objects.requireNonNull(receiptQuery, "receiptQuery");
        this.verificationRepository = Objects.requireNonNull(
                verificationRepository, "verificationRepository");
    }

    public Mono<Integer> projectRun(UUID runId) {
        UUID value = Objects.requireNonNull(runId, "runId");
        return receiptQuery.findReceipts(value)
                .collectList()
                .flatMap(receipts -> projectAll(value, receipts));
    }

    private Mono<Integer> projectAll(
            UUID runId,
            List<WorkspaceExecutionReceiptQuery.ReceiptReference> receipts
    ) {
        if (receipts.isEmpty()) {
            return Mono.error(new WorkspaceVerificationException(
                    "EXECUTION_EVIDENCE_ABSENT",
                    "Завершённый запуск не содержит проверяемых квитанций шагов"));
        }
        if (new java.util.LinkedHashSet<>(receipts.stream()
                .map(WorkspaceExecutionReceiptQuery.ReceiptReference::receiptId).toList()).size()
                != receipts.size()) {
            return Mono.error(new WorkspaceVerificationException(
                    "EXECUTION_EVIDENCE_DUPLICATED",
                    "Завершённый запуск содержит повторяющиеся квитанции шагов"));
        }
        return reactor.core.publisher.Flux.fromIterable(receipts)
                .concatMap(reference -> verificationRepository.acceptEvidence(
                                new WorkspaceVerificationCommands.AcceptExecutionEvidence(
                                        stableEvidenceId(reference.receiptId()),
                                        reference.receiptId(),
                                        EvidenceKind.CHECK,
                                        "workspace-evidence:" + reference.receiptId()))
                        .flatMap(evidence -> evidence.verified()
                                ? verificationRepository.recordVerifiedCheck(
                                new WorkspaceVerificationCommands.RecordVerifiedCheck(
                                        stableCheckId(reference.receiptId()),
                                        evidence.id(),
                                        reference.checkType(),
                                        "Проверенный результат шага рабочего маршрута",
                                        "workspace-check:" + reference.receiptId()))
                                : Mono.error(new WorkspaceVerificationException(
                                "EXECUTION_EVIDENCE_UNVERIFIED",
                                "Квитанция шага не прошла серверную проверку"))))
                .count()
                .map(Math::toIntExact);
    }

    static UUID stableEvidenceId(UUID receiptId) {
        return UUID.nameUUIDFromBytes(("workspace-execution-evidence\u0000" + receiptId)
                .getBytes(StandardCharsets.UTF_8));
    }

    static UUID stableCheckId(UUID receiptId) {
        return UUID.nameUUIDFromBytes(("workspace-execution-check\u0000" + receiptId)
                .getBytes(StandardCharsets.UTF_8));
    }
}
