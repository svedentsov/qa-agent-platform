package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationContracts.*;

/**
 * Команды намеренно не принимают worker, lease и fencing: эти значения извлекаются из БД.
 */
public final class WorkspaceVerificationCommands {
    private WorkspaceVerificationCommands() {
    }

    public record AcceptExecutionEvidence(
        UUID evidenceReceiptId,
        UUID executionReceiptId,
        EvidenceKind kind,
        String idempotencyKey
    ) {
        public AcceptExecutionEvidence {
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
            executionReceiptId = uuid(executionReceiptId, "executionReceiptId");
            kind = java.util.Objects.requireNonNull(kind, "kind");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record RecordManualCheck(
        UUID checkId,
        UUID workspaceId,
        String checkType,
        String note,
        String actor,
        String idempotencyKey
    ) {
        public RecordManualCheck {
            checkId = uuid(checkId, "checkId");
            workspaceId = uuid(workspaceId, "workspaceId");
            checkType = token(checkType, "checkType");
            note = text(note, "note", 16_000);
            actor = text(actor, "actor", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record RecordVerifiedCheck(
        UUID checkId,
        UUID evidenceReceiptId,
        String checkType,
        String summary,
        String idempotencyKey
    ) {
        public RecordVerifiedCheck {
            checkId = uuid(checkId, "checkId");
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
            checkType = token(checkType, "checkType");
            summary = text(summary, "summary", 16_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record TransitionCheck(
        UUID checkId,
        long expectedVersion,
        VerificationStatus targetStatus,
        UUID evidenceReceiptId,
        String reason,
        String idempotencyKey
    ) {
        public TransitionCheck {
            checkId = uuid(checkId, "checkId");
            expectedVersion = version(expectedVersion);
            targetStatus = java.util.Objects.requireNonNull(targetStatus, "targetStatus");
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record RecordManualFinding(
        UUID findingId,
        UUID workspaceId,
        String findingType,
        String severity,
        String observation,
        String actor,
        String idempotencyKey
    ) {
        public RecordManualFinding {
            findingId = uuid(findingId, "findingId");
            workspaceId = uuid(workspaceId, "workspaceId");
            findingType = token(findingType, "findingType");
            severity = token(severity, "severity");
            observation = text(observation, "observation", 16_000);
            actor = text(actor, "actor", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record RecordVerifiedFinding(
        UUID findingId,
        UUID evidenceReceiptId,
        String findingType,
        String severity,
        String summary,
        String idempotencyKey
    ) {
        public RecordVerifiedFinding {
            findingId = uuid(findingId, "findingId");
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
            findingType = token(findingType, "findingType");
            severity = token(severity, "severity");
            summary = text(summary, "summary", 16_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record TransitionFinding(
        UUID findingId,
        long expectedVersion,
        VerificationStatus targetStatus,
        UUID evidenceReceiptId,
        String reason,
        String idempotencyKey
    ) {
        public TransitionFinding {
            findingId = uuid(findingId, "findingId");
            expectedVersion = version(expectedVersion);
            targetStatus = java.util.Objects.requireNonNull(targetStatus, "targetStatus");
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record OpenDefect(
        UUID defectId,
        UUID confirmedFindingId,
        String severity,
        String idempotencyKey
    ) {
        public OpenDefect {
            defectId = uuid(defectId, "defectId");
            confirmedFindingId = uuid(confirmedFindingId, "confirmedFindingId");
            severity = token(severity, "severity");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record LinkFix(
        UUID defectId,
        long expectedVersion,
        String fixReference,
        String idempotencyKey
    ) {
        public LinkFix {
            defectId = uuid(defectId, "defectId");
            expectedVersion = version(expectedVersion);
            fixReference = text(fixReference, "fixReference", 512);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record StartRetest(
        UUID retestRunId,
        UUID defectId,
        UUID executionRunId,
        long expectedDefectVersion,
        String idempotencyKey
    ) {
        public StartRetest {
            retestRunId = uuid(retestRunId, "retestRunId");
            defectId = uuid(defectId, "defectId");
            executionRunId = uuid(executionRunId, "executionRunId");
            expectedDefectVersion = version(expectedDefectVersion);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record CompleteRetest(
        UUID retestRunId,
        long expectedVersion,
        UUID evidenceReceiptId,
        String idempotencyKey
    ) {
        public CompleteRetest {
            retestRunId = uuid(retestRunId, "retestRunId");
            expectedVersion = version(expectedVersion);
            evidenceReceiptId = uuid(evidenceReceiptId, "evidenceReceiptId");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record TransitionRetest(
        UUID retestRunId,
        long expectedVersion,
        VerificationStatus targetStatus,
        String reason,
        String idempotencyKey
    ) {
        public TransitionRetest {
            retestRunId = uuid(retestRunId, "retestRunId");
            expectedVersion = version(expectedVersion);
            targetStatus = java.util.Objects.requireNonNull(targetStatus, "targetStatus");
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record CloseDefect(
        UUID defectId,
        long expectedVersion,
        UUID retestRunId,
        String idempotencyKey
    ) {
        public CloseDefect {
            defectId = uuid(defectId, "defectId");
            expectedVersion = version(expectedVersion);
            retestRunId = uuid(retestRunId, "retestRunId");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }
}
