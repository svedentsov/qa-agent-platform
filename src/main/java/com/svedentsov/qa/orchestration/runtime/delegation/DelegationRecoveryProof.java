package com.svedentsov.qa.orchestration.runtime.delegation;

record DelegationRecoveryProof(
        String proofJson,
        String proofFingerprint
) {
    public DelegationRecoveryProof {
        proofJson = DelegationValidation.jsonObject(proofJson, "proofJson");
        proofFingerprint = DelegationValidation.fingerprint(proofFingerprint, "proofFingerprint");
    }
}
