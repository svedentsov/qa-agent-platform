package com.svedentsov.qa.orchestration.runtime.grounding;

import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Deterministic, conservative aggregation of persisted server assessments. */
final class GroundingAssessmentAggregator {

    private GroundingAssessmentAggregator() {
    }

    static GroundingAssessment aggregate(
            List<GroundingAssessment> assessments,
            Instant now
    ) {
        List<GroundingAssessment> values = List.copyOf(assessments == null ? List.of() : assessments);
        Instant evaluatedAt = Objects.requireNonNull(now, "now");
        if (values.isEmpty()) {
            return GroundingAssessment.notAssessed();
        }
        return new GroundingAssessment(
                aggregateTrust(values),
                aggregateFreshness(values, evaluatedAt),
                aggregateContradictions(values),
                values.size(),
                evaluatedAt,
                AssessmentOrigin.AGGREGATED
        );
    }

    private static TrustAssessment aggregateTrust(List<GroundingAssessment> values) {
        Set<TrustBasis> bases = EnumSet.noneOf(TrustBasis.class);
        boolean authorized = true;
        boolean integrityVerified = true;
        TrustStatus status = TrustStatus.TRUSTED;
        for (GroundingAssessment assessment : values) {
            TrustAssessment trust = assessment.trust();
            bases.addAll(trust.bases());
            authorized &= trust.authorized();
            integrityVerified &= trust.integrityVerified();
            status = weaker(status, trust.status());
        }
        return new TrustAssessment(bases, status, authorized, integrityVerified);
    }

    private static TrustStatus weaker(TrustStatus left, TrustStatus right) {
        return trustRank(left) >= trustRank(right) ? left : right;
    }

    private static int trustRank(TrustStatus status) {
        return switch (status) {
            case TRUSTED -> 0;
            case POLICY_ALLOWED -> 1;
            case UNVERIFIED -> 2;
            case SYNTHETIC -> 3;
            case UNKNOWN -> 4;
        };
    }

    private static FreshnessAssessment aggregateFreshness(
            List<GroundingAssessment> values,
            Instant now
    ) {
        FreshnessStatus status = FreshnessStatus.CURRENT;
        Instant asOf = null;
        Instant validUntil = null;
        for (GroundingAssessment assessment : values) {
            FreshnessAssessment freshness = assessment.freshness();
            FreshnessStatus candidate = freshness.validUntil() != null
                    && freshness.validUntil().isBefore(now)
                    ? FreshnessStatus.EXPIRED
                    : freshness.status();
            if (freshnessRank(candidate) > freshnessRank(status)) {
                status = candidate;
            }
            if (freshness.asOf() != null && (asOf == null || freshness.asOf().isBefore(asOf))) {
                asOf = freshness.asOf();
            }
            if (freshness.validUntil() != null
                    && (validUntil == null || freshness.validUntil().isBefore(validUntil))) {
                validUntil = freshness.validUntil();
            }
        }
        if (status == FreshnessStatus.UNKNOWN || status == FreshnessStatus.NOT_ASSESSED) {
            return new FreshnessAssessment(status, null, null);
        }
        return new FreshnessAssessment(status, asOf, validUntil);
    }

    private static int freshnessRank(FreshnessStatus status) {
        return switch (status) {
            case CURRENT -> 0;
            case PINNED_SNAPSHOT -> 1;
            case UNKNOWN, NOT_ASSESSED -> 2;
            case STALE -> 3;
            case EXPIRED -> 4;
        };
    }

    private static ContradictionAssessment aggregateContradictions(
            List<GroundingAssessment> values
    ) {
        return values.stream()
                .map(GroundingAssessment::contradiction)
                .max(Comparator.comparingInt(value -> contradictionRank(value.status())))
                .orElseGet(ContradictionAssessment::unknown);
    }

    private static int contradictionRank(ContradictionStatus status) {
        return switch (status) {
            case NOT_APPLICABLE -> 0;
            case NOT_DETECTED -> 1;
            case UNKNOWN -> 2;
            case CONFLICT -> 3;
            case CONFIRMED -> 4;
        };
    }
}
