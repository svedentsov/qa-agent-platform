package com.svedentsov.qa.orchestration.runtime.grounding;

public enum ContradictionReason {
    SINGLE_SOURCE,
    NO_COMPARABLE_CLAIMS,
    NO_CONFLICTING_STRUCTURED_CLAIMS,
    CLAIM_VALUE_CONFLICT,
    EXPLICIT_RECEIPT,
    ASSESSMENT_MISSING
}
