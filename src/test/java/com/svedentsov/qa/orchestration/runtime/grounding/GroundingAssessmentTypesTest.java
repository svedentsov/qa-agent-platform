package com.svedentsov.qa.orchestration.runtime.grounding;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GroundingAssessmentTypesTest {

    @Test
    void normalizerUsesOneVersionedCanonicalFormAndFingerprint() {
        GroundingClaim text = GroundingClaim.normalize(
                GroundingComparisonScope.ACCEPTED_TURN,
                GroundingValueType.TEXT,
                "  Release\u3000Status ",
                "  READY   FOR   QA "
        );
        GroundingClaim number = GroundingClaim.normalize(
                GroundingComparisonScope.ACCEPTED_TURN,
                GroundingValueType.NUMBER,
                "failure-rate",
                "01.2300"
        );

        assertThat(text.claimKey()).isEqualTo("release status");
        assertThat(text.normalizedValue()).isEqualTo("ready for qa");
        assertThat(text.normalizationRuleVersion())
                .isEqualTo(GroundingClaimNormalizer.CURRENT_RULE_VERSION);
        assertThat(text.fingerprint()).matches("^[0-9a-f]{64}$");
        assertThat(number.normalizedValue()).isEqualTo("1.23");
    }

    @Test
    void aggregateUsesOldestAsOfAndCannotHideOneUnverifiedEntry() {
        Instant old = Instant.parse("2026-07-01T00:00:00Z");
        Instant recent = Instant.parse("2026-07-10T00:00:00Z");
        GroundingAssessment allowed = assessment(
                new TrustAssessment(
                        Set.of(TrustBasis.USER_BOUND),
                        TrustStatus.POLICY_ALLOWED,
                        true,
                        true
                ),
                old
        );
        GroundingAssessment weak = assessment(
                new TrustAssessment(
                        Set.of(TrustBasis.AUTHORIZATION_ONLY),
                        TrustStatus.UNVERIFIED,
                        true,
                        true
                ),
                recent
        );

        GroundingAssessment aggregate = GroundingAssessmentAggregator.aggregate(
                List.of(allowed, weak),
                recent.plusSeconds(1)
        );

        assertThat(aggregate.trust().status()).isEqualTo(TrustStatus.UNVERIFIED);
        assertThat(aggregate.trust().acceptableForGroundedCompletion()).isFalse();
        assertThat(aggregate.freshness().asOf()).isEqualTo(old);
    }

    @Test
    void impossibleTrustContradictionAndUnknownFreshnessShapesAreRejected() {
        assertThatThrownBy(() -> new TrustAssessment(
                Set.of(TrustBasis.AUTHORIZATION_ONLY),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContradictionAssessment(
                ContradictionStatus.NOT_DETECTED,
                ContradictionReason.EXPLICIT_RECEIPT
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FreshnessAssessment(
                FreshnessStatus.UNKNOWN,
                Instant.now(),
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private GroundingAssessment assessment(TrustAssessment trust, Instant asOf) {
        return new GroundingAssessment(
                trust,
                new FreshnessAssessment(FreshnessStatus.CURRENT, asOf, null),
                new ContradictionAssessment(
                        ContradictionStatus.NOT_APPLICABLE,
                        ContradictionReason.SINGLE_SOURCE
                ),
                1,
                asOf,
                AssessmentOrigin.SERVER_DERIVED
        );
    }
}
