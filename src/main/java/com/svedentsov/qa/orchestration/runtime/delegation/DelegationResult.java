package com.svedentsov.qa.orchestration.runtime.delegation;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record DelegationResult(
        UUID resultId,
        UUID handleId,
        long claimGeneration,
        DelegationOutcome outcome,
        UUID childRunId,
        String resultJson,
        int resultSchemaVersion,
        String resultFingerprint,
        Instant createdAt
) {
    public DelegationResult {
        resultId = Objects.requireNonNull(resultId, "resultId");
        handleId = Objects.requireNonNull(handleId, "handleId");
        if (claimGeneration < 1) {
            throw new IllegalArgumentException("claimGeneration must be positive");
        }
        outcome = Objects.requireNonNull(outcome, "outcome");
        childRunId = Objects.requireNonNull(childRunId, "childRunId");
        resultJson = DelegationValidation.jsonObject(resultJson, "resultJson");
        if (resultSchemaVersion < 1) {
            throw new IllegalArgumentException("resultSchemaVersion must be positive");
        }
        resultFingerprint = DelegationValidation.fingerprint(resultFingerprint, "resultFingerprint");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }
}
