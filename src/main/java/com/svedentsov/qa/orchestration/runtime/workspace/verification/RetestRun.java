package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/** Отдельный долговечный прогон повторной проверки после конкретного исправления. */
public record RetestRun(
    UUID id,
    UUID workspaceId,
    UUID defectId,
    UUID sourceRunId,
    UUID executionRunId,
    String fixReference,
    VerificationStatus status,
    UUID executionReceiptId,
    UUID evidenceReceiptId,
    long version,
    Instant readyAt,
    Instant startedAt,
    Instant finishedAt,
    Instant createdAt,
    Instant updatedAt
) {
    public RetestRun {
        id = uuid(id, "id ретеста");
        workspaceId = uuid(workspaceId, "workspaceId");
        defectId = uuid(defectId, "defectId");
        sourceRunId = uuid(sourceRunId, "sourceRunId");
        executionRunId = uuid(executionRunId, "executionRunId");
        fixReference = text(fixReference, "fixReference", 512);
        status = java.util.Objects.requireNonNull(status, "status");
        version = VerificationContracts.version(version);
        createdAt = instant(createdAt, "createdAt");
        updatedAt = instant(updatedAt, "updatedAt");
        if (sourceRunId.equals(executionRunId)) {
            throw new IllegalArgumentException("Ретест должен быть отдельным прогоном");
        }
        if (status == VerificationStatus.PASSED && (executionReceiptId == null || evidenceReceiptId == null)) {
            throw new IllegalArgumentException("Успешный ретест требует проверенные квитанции");
        }
    }
}
