package com.svedentsov.qa.orchestration.runtime.grounding;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Typed decision input persisted beside evidence and aggregated for the final manifest. */
public record GroundingAssessment(
        TrustAssessment trust,
        FreshnessAssessment freshness,
        ContradictionAssessment contradiction,
        int evidenceCount,
        Instant assessedAt,
        AssessmentOrigin origin
) {

    public GroundingAssessment {
        trust = Objects.requireNonNull(trust, "trust");
        freshness = Objects.requireNonNull(freshness, "freshness");
        contradiction = Objects.requireNonNull(contradiction, "contradiction");
        if (evidenceCount < 0) {
            throw new IllegalArgumentException("evidenceCount must be non-negative");
        }
        assessedAt = Objects.requireNonNull(assessedAt, "assessedAt");
        origin = Objects.requireNonNull(origin, "origin");
    }

    public static GroundingAssessment legacyUnknown(Instant assessedAt) {
        return new GroundingAssessment(
                TrustAssessment.unknown(),
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                1,
                Objects.requireNonNull(assessedAt, "assessedAt"),
                AssessmentOrigin.LEGACY_BACKFILL
        );
    }

    public static GroundingAssessment notAssessed() {
        return new GroundingAssessment(
                TrustAssessment.unknown(),
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                0,
                Instant.EPOCH,
                AssessmentOrigin.AGGREGATED
        );
    }

    /** Conservative aggregate used by strict completion decisions. */
    public static GroundingAssessment aggregate(
            List<GroundingAssessment> assessments,
            Instant now
    ) {
        return GroundingAssessmentAggregator.aggregate(assessments, now);
    }
}
