package com.svedentsov.qa.orchestration.runtime.grounding;

import java.util.Objects;

public record ContradictionAssessment(
        ContradictionStatus status,
        ContradictionReason reason
) {

    public ContradictionAssessment {
        status = Objects.requireNonNull(status, "status");
        reason = Objects.requireNonNull(reason, "reason");
        boolean valid = switch (status) {
            case NOT_APPLICABLE -> reason == ContradictionReason.SINGLE_SOURCE
                    || reason == ContradictionReason.NO_COMPARABLE_CLAIMS;
            case NOT_DETECTED -> reason == ContradictionReason.NO_CONFLICTING_STRUCTURED_CLAIMS;
            case CONFLICT -> reason == ContradictionReason.CLAIM_VALUE_CONFLICT;
            case CONFIRMED -> reason == ContradictionReason.EXPLICIT_RECEIPT;
            case UNKNOWN -> reason == ContradictionReason.ASSESSMENT_MISSING;
        };
        if (!valid) {
            throw new IllegalArgumentException("contradiction status and reason do not agree");
        }
    }

    public static ContradictionAssessment unknown() {
        return new ContradictionAssessment(
                ContradictionStatus.UNKNOWN,
                ContradictionReason.ASSESSMENT_MISSING
        );
    }

    public boolean blocksGroundedCompletion() {
        return status == ContradictionStatus.CONFLICT
                || status == ContradictionStatus.CONFIRMED
                || status == ContradictionStatus.UNKNOWN;
    }
}
