package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.durability.QueueLease;

import java.util.Objects;
import java.util.UUID;

record DelegationReentryClaim(
        UUID outboxId,
        UUID handleId,
        UUID resultId,
        String eventKey,
        DelegationParentCoordinates parent,
        DelegationOutcome outcome,
        UUID childRunId,
        String resultJson,
        int resultSchemaVersion,
        String resultFingerprint,
        QueueLease lease,
        int attemptCount,
        int maxAttempts
) {
    public DelegationReentryClaim {
        outboxId = Objects.requireNonNull(outboxId, "outboxId");
        handleId = Objects.requireNonNull(handleId, "handleId");
        resultId = Objects.requireNonNull(resultId, "resultId");
        eventKey = DelegationValidation.text(eventKey, "eventKey", 280);
        parent = Objects.requireNonNull(parent, "parent");
        outcome = Objects.requireNonNull(outcome, "outcome");
        childRunId = Objects.requireNonNull(childRunId, "childRunId");
        resultJson = DelegationValidation.jsonObject(resultJson, "resultJson");
        if (resultSchemaVersion < 1) {
            throw new IllegalArgumentException("resultSchemaVersion must be positive");
        }
        resultFingerprint = DelegationValidation.fingerprint(resultFingerprint, "resultFingerprint");
        lease = Objects.requireNonNull(lease, "lease");
        if (!outboxId.equals(lease.workItemId())) {
            throw new IllegalArgumentException("lease workItemId must match outboxId");
        }
        if (attemptCount < 1 || maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must be between one and maxAttempts");
        }
    }
}
