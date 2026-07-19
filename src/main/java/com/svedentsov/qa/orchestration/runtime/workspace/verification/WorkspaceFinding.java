package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/** Наблюдение или подтверждённая находка, связанная с неизменяемым доказательством. */
public record WorkspaceFinding(
    UUID id,
    UUID workspaceId,
    UUID runId,
    UUID stepId,
    UUID taskId,
    String findingType,
    String severity,
    String summary,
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
    public WorkspaceFinding {
        id = uuid(id, "id находки");
        workspaceId = uuid(workspaceId, "workspaceId");
        findingType = token(findingType, "findingType");
        severity = token(severity, "severity");
        summary = text(summary, "summary", 4_000);
        status = java.util.Objects.requireNonNull(status, "status");
        origin = java.util.Objects.requireNonNull(origin, "origin");
        integrity = java.util.Objects.requireNonNull(integrity, "integrity");
        version = VerificationContracts.version(version);
        createdAt = instant(createdAt, "createdAt");
        updatedAt = instant(updatedAt, "updatedAt");
        if (origin.manual() && status == VerificationStatus.PASSED) {
            throw new IllegalArgumentException("Ручное наблюдение не может стать подтверждённой находкой");
        }
        if (integrity == EvidenceIntegrity.VERIFIED) {
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
        }
    }

    public boolean confirmed() {
        return status == VerificationStatus.PASSED
            && integrity == EvidenceIntegrity.VERIFIED
            && evidenceReceiptId != null;
    }
}
