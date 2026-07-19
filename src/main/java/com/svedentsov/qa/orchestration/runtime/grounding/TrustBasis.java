package com.svedentsov.qa.orchestration.runtime.grounding;

/** Why content may be considered usable; authorization alone is never content authority. */
public enum TrustBasis {
    CONTENT_AUTHORITY,
    USER_BOUND,
    TENANT_CONTROLLED,
    AUTHORIZATION_ONLY,
    SYNTHETIC,
    UNKNOWN
}
