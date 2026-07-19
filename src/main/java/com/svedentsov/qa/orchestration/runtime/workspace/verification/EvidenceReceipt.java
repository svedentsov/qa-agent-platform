package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/**
 * Неизменяемая квитанция, построенная только из проверенного результата ORCH-402.
 */
public record EvidenceReceipt(
    UUID id,
    UUID workspaceId,
    UUID runId,
    UUID stepId,
    UUID taskId,
    String workerId,
    long fencingToken,
    UUID executionReceiptId,
    EvidenceKind kind,
    EvidenceOrigin origin,
    EvidenceIntegrity integrity,
    VerificationStatus outcome,
    String contentHash,
    String sourceReceiptDigest,
    Instant observedAt,
    Instant verifiedAt,
    Instant createdAt
) {
    public EvidenceReceipt {
        id = uuid(id, "id квитанции доказательства");
        workspaceId = uuid(workspaceId, "workspaceId");
        kind = java.util.Objects.requireNonNull(kind, "kind");
        origin = java.util.Objects.requireNonNull(origin, "origin");
        integrity = java.util.Objects.requireNonNull(integrity, "integrity");
        outcome = java.util.Objects.requireNonNull(outcome, "outcome");
        contentHash = hash(contentHash, "contentHash");
        observedAt = instant(observedAt, "observedAt");
        createdAt = instant(createdAt, "createdAt");
        if (integrity == EvidenceIntegrity.VERIFIED) {
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            workerId = token(workerId, "workerId");
            if (fencingToken < 0) {
                throw new IllegalArgumentException("fencingToken не может быть отрицательным");
            }
            executionReceiptId = uuid(executionReceiptId, "executionReceiptId");
            sourceReceiptDigest = hash(sourceReceiptDigest, "sourceReceiptDigest");
            verifiedAt = instant(verifiedAt, "verifiedAt");
            if (origin != EvidenceOrigin.EXECUTION_RECEIPT) {
                throw new IllegalArgumentException("Проверенная квитанция должна происходить из исполнения");
            }
        } else if (!origin.manual()) {
            throw new IllegalArgumentException("Непроверенная квитанция должна быть явно помечена как ручная или старая");
        }
    }

    public boolean verified() {
        return integrity == EvidenceIntegrity.VERIFIED
            && origin == EvidenceOrigin.EXECUTION_RECEIPT
            && executionReceiptId != null;
    }
}
