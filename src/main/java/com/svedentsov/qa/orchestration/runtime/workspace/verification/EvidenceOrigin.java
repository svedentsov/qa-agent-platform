package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Происхождение доказательства. */
public enum EvidenceOrigin {
    EXECUTION_RECEIPT,
    MANUAL_NOTE,
    MANUAL_OBSERVATION,
    LEGACY_UNVERIFIED;

    public boolean manual() {
        return this == MANUAL_NOTE || this == MANUAL_OBSERVATION || this == LEGACY_UNVERIFIED;
    }
}
