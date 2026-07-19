package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.UUID;

record DelegationResultDraft(
        DelegationOutcome outcome,
        UUID childRunId,
        String resultJson,
        int resultSchemaVersion,
        String resultFingerprint
) {
    public DelegationResultDraft {
        outcome = Objects.requireNonNull(outcome, "outcome");
        childRunId = Objects.requireNonNull(childRunId, "childRunId");
        resultJson = DelegationValidation.jsonObject(resultJson, "resultJson");
        if (resultSchemaVersion < 1) {
            throw new IllegalArgumentException("resultSchemaVersion must be positive");
        }
        resultFingerprint = DelegationValidation.fingerprint(resultFingerprint, "resultFingerprint");
    }
}
