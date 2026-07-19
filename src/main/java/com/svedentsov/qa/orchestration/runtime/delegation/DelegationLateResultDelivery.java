package com.svedentsov.qa.orchestration.runtime.delegation;

/** Exact immutable projection used by the fenced re-entry transaction. */
record DelegationLateResultDelivery(
        String content,
        String contentFingerprint
) {
    public DelegationLateResultDelivery {
        content = DelegationValidation.text(content, "content", 262_144);
        contentFingerprint = DelegationValidation.fingerprint(contentFingerprint, "contentFingerprint");
    }
}
