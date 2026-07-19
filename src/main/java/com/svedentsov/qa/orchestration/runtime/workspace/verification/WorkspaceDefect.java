package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/** Дефект со ссылками на исходное доказательство, исправление и отдельный ретест. */
public record WorkspaceDefect(
    UUID id,
    UUID workspaceId,
    UUID sourceRunId,
    UUID sourceFindingId,
    UUID originalEvidenceReceiptId,
    String severity,
    DefectStatus status,
    String fixReference,
    UUID currentRetestRunId,
    EvidenceOrigin origin,
    EvidenceIntegrity integrity,
    long version,
    Instant openedAt,
    Instant fixedAt,
    Instant closedAt,
    Instant createdAt,
    Instant updatedAt
) {
    public WorkspaceDefect {
        id = uuid(id, "id дефекта");
        workspaceId = uuid(workspaceId, "workspaceId");
        severity = token(severity, "severity");
        status = java.util.Objects.requireNonNull(status, "status");
        origin = java.util.Objects.requireNonNull(origin, "origin");
        integrity = java.util.Objects.requireNonNull(integrity, "integrity");
        version = VerificationContracts.version(version);
        createdAt = instant(createdAt, "createdAt");
        updatedAt = instant(updatedAt, "updatedAt");
        if (integrity == EvidenceIntegrity.VERIFIED) {
            sourceRunId = uuid(sourceRunId, "sourceRunId");
            sourceFindingId = uuid(sourceFindingId, "sourceFindingId");
            originalEvidenceReceiptId = uuid(originalEvidenceReceiptId, "originalEvidenceReceiptId");
        }
        if (status == DefectStatus.CLOSED && (currentRetestRunId == null || closedAt == null)) {
            throw new IllegalArgumentException("Закрытый дефект должен ссылаться на подтверждённый ретест");
        }
    }
}
