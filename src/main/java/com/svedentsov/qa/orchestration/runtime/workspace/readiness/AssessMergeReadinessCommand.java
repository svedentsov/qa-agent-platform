package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.readiness.ReadinessContracts.*;

/** Команда не принимает состояния или доказательства: они загружаются только из PostgreSQL. */
public record AssessMergeReadinessCommand(
    UUID decisionId,
    UUID workspaceId,
    UUID runId,
    String idempotencyKey,
    String requestedBy
) {
    public AssessMergeReadinessCommand {
        decisionId = uuid(decisionId, "decisionId");
        workspaceId = uuid(workspaceId, "workspaceId");
        runId = uuid(runId, "runId");
        idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        requestedBy = text(requestedBy, "requestedBy", 160);
    }
}
