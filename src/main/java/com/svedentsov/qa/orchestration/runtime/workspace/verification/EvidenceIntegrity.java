package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Результат проверки целостности доказательства. */
public enum EvidenceIntegrity {
    VERIFIED,
    MANUAL_UNVERIFIED,
    LEGACY_UNVERIFIED,
    INVALID
}
