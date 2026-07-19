package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/** Типизированная проверка; ручная запись всегда остаётся UNKNOWN. */
public record WorkspaceCheck(
    UUID id,
    UUID workspaceId,
    UUID runId,
    UUID stepId,
    UUID taskId,
    String checkType,
    VerificationStatus status,
    EvidenceOrigin origin,
    EvidenceIntegrity integrity,
    UUID evidenceReceiptId,
    long version,
    Instant readyAt,
    Instant startedAt,
    Instant finishedAt,
    Instant createdAt,
    Instant updatedAt
) {
    public WorkspaceCheck {
        id = uuid(id, "id проверки");
        workspaceId = uuid(workspaceId, "workspaceId");
        checkType = token(checkType, "checkType");
        status = java.util.Objects.requireNonNull(status, "status");
        origin = java.util.Objects.requireNonNull(origin, "origin");
        integrity = java.util.Objects.requireNonNull(integrity, "integrity");
        version = VerificationContracts.version(version);
        createdAt = instant(createdAt, "createdAt");
        updatedAt = instant(updatedAt, "updatedAt");
        if (origin.manual() && status == VerificationStatus.PASSED) {
            throw new IllegalArgumentException("Ручная проверка не может иметь статус PASSED");
        }
        if (integrity == EvidenceIntegrity.VERIFIED) {
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
        }
    }

    public boolean verifiedPassed() {
        return status == VerificationStatus.PASSED
            && integrity == EvidenceIntegrity.VERIFIED
            && origin == EvidenceOrigin.EXECUTION_RECEIPT
            && evidenceReceiptId != null;
    }
}
