package com.svedentsov.qa.orchestration.runtime.grounding;

import java.time.Instant;
import java.util.Objects;

public record FreshnessAssessment(
        FreshnessStatus status,
        Instant asOf,
        Instant validUntil
) {

    public FreshnessAssessment {
        status = Objects.requireNonNull(status, "status");
        if (validUntil != null && asOf == null) {
            throw new IllegalArgumentException("validUntil requires asOf");
        }
        if (validUntil != null && validUntil.isBefore(asOf)) {
            throw new IllegalArgumentException("validUntil must not be before asOf");
        }
        if ((status == FreshnessStatus.UNKNOWN || status == FreshnessStatus.NOT_ASSESSED)
                && (asOf != null || validUntil != null)) {
            throw new IllegalArgumentException(
                    "unknown or unassessed freshness must not carry timestamps"
            );
        }
        if ((status == FreshnessStatus.CURRENT
                || status == FreshnessStatus.PINNED_SNAPSHOT
                || status == FreshnessStatus.STALE
                || status == FreshnessStatus.EXPIRED) && asOf == null) {
            throw new IllegalArgumentException("assessed freshness requires asOf");
        }
    }

    public static FreshnessAssessment notAssessed() {
        return new FreshnessAssessment(FreshnessStatus.NOT_ASSESSED, null, null);
    }

    public boolean acceptableForGroundedCompletion(Instant now) {
        if (status != FreshnessStatus.CURRENT && status != FreshnessStatus.PINNED_SNAPSHOT) {
            return false;
        }
        return validUntil == null || !validUntil.isBefore(Objects.requireNonNull(now, "now"));
    }
}
