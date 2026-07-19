package com.svedentsov.qa.orchestration.runtime.grounding;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class GroundingBoundaryContractsTest {

    private static final Instant NOW = Instant.parse("2026-07-14T12:00:00Z");

    @Test
    void trustAssessmentEnforcesEveryStatusBasisAndCompletionBoundary() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new TrustAssessment(null, TrustStatus.UNVERIFIED, true, true));
        assertThatNullPointerException().isThrownBy(() ->
                new TrustAssessment(Set.of(TrustBasis.USER_BOUND), null, true, true));
        assertThatIllegalArgumentException().isThrownBy(() -> new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.TRUSTED,
                true,
                true
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new TrustAssessment(
                Set.of(TrustBasis.AUTHORIZATION_ONLY),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        ));
        for (TrustBasis forbidden : List.of(
                TrustBasis.AUTHORIZATION_ONLY,
                TrustBasis.SYNTHETIC,
                TrustBasis.UNKNOWN
        )) {
            assertThatIllegalArgumentException().isThrownBy(() -> new TrustAssessment(
                    Set.of(TrustBasis.USER_BOUND, forbidden),
                    TrustStatus.POLICY_ALLOWED,
                    true,
                    true
            ));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.SYNTHETIC,
                true,
                true
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.UNKNOWN,
                true,
                true
        ));

        TrustAssessment trusted = new TrustAssessment(
                Set.of(TrustBasis.CONTENT_AUTHORITY),
                TrustStatus.TRUSTED,
                true,
                true
        );
        TrustAssessment userBound = new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        );
        TrustAssessment tenantBound = new TrustAssessment(
                Set.of(TrustBasis.TENANT_CONTROLLED),
                TrustStatus.POLICY_ALLOWED,
                true,
                true
        );
        TrustAssessment synthetic = new TrustAssessment(
                Set.of(TrustBasis.SYNTHETIC),
                TrustStatus.SYNTHETIC,
                true,
                true
        );
        TrustAssessment unknown = TrustAssessment.unknown();
        assertThat(trusted.acceptableForGroundedCompletion()).isTrue();
        assertThat(userBound.acceptableForGroundedCompletion()).isTrue();
        assertThat(tenantBound.acceptableForGroundedCompletion()).isTrue();
        assertThat(synthetic.acceptableForGroundedCompletion()).isFalse();
        assertThat(unknown.acceptableForGroundedCompletion()).isFalse();
        assertThat(new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.POLICY_ALLOWED,
                false,
                true
        ).acceptableForGroundedCompletion()).isFalse();
        assertThat(new TrustAssessment(
                Set.of(TrustBasis.USER_BOUND),
                TrustStatus.POLICY_ALLOWED,
                true,
                false
        ).acceptableForGroundedCompletion()).isFalse();
    }

    @Test
    void freshnessAssessmentEnforcesTimestampShapesAndCurrentWindow() {
        assertThatNullPointerException().isThrownBy(() ->
                new FreshnessAssessment(null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new FreshnessAssessment(FreshnessStatus.CURRENT, null, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> new FreshnessAssessment(
                FreshnessStatus.CURRENT,
                NOW,
                NOW.minusSeconds(1)
        ));
        for (FreshnessStatus status : List.of(
                FreshnessStatus.UNKNOWN,
                FreshnessStatus.NOT_ASSESSED
        )) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new FreshnessAssessment(status, NOW, null));
        }
        for (FreshnessStatus status : List.of(
                FreshnessStatus.CURRENT,
                FreshnessStatus.PINNED_SNAPSHOT,
                FreshnessStatus.STALE,
                FreshnessStatus.EXPIRED
        )) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new FreshnessAssessment(status, null, null));
        }

        assertThat(FreshnessAssessment.notAssessed().acceptableForGroundedCompletion(NOW))
                .isFalse();
        assertThat(new FreshnessAssessment(FreshnessStatus.STALE, NOW, null)
                .acceptableForGroundedCompletion(NOW)).isFalse();
        assertThat(new FreshnessAssessment(FreshnessStatus.CURRENT, NOW, null)
                .acceptableForGroundedCompletion(NOW)).isTrue();
        assertThat(new FreshnessAssessment(
                FreshnessStatus.PINNED_SNAPSHOT,
                NOW.minusSeconds(1),
                NOW.plusSeconds(1)
        ).acceptableForGroundedCompletion(NOW)).isTrue();
        assertThat(new FreshnessAssessment(
                FreshnessStatus.CURRENT,
                NOW.minusSeconds(2),
                NOW.minusSeconds(1)
        ).acceptableForGroundedCompletion(NOW)).isFalse();
        assertThatNullPointerException().isThrownBy(() -> new FreshnessAssessment(
                FreshnessStatus.CURRENT,
                NOW,
                NOW.plusSeconds(1)
        ).acceptableForGroundedCompletion(null));
    }

    @Test
    void contradictionAssessmentValidatesEveryStatusReasonPairAndBlockingStatus() {
        assertThatNullPointerException().isThrownBy(() ->
                new ContradictionAssessment(null, ContradictionReason.SINGLE_SOURCE));
        assertThatNullPointerException().isThrownBy(() ->
                new ContradictionAssessment(ContradictionStatus.NOT_APPLICABLE, null));

        List<ContradictionAssessment> valid = List.of(
                new ContradictionAssessment(
                        ContradictionStatus.NOT_APPLICABLE,
                        ContradictionReason.SINGLE_SOURCE
                ),
                new ContradictionAssessment(
                        ContradictionStatus.NOT_APPLICABLE,
                        ContradictionReason.NO_COMPARABLE_CLAIMS
                ),
                new ContradictionAssessment(
                        ContradictionStatus.NOT_DETECTED,
                        ContradictionReason.NO_CONFLICTING_STRUCTURED_CLAIMS
                ),
                new ContradictionAssessment(
                        ContradictionStatus.CONFLICT,
                        ContradictionReason.CLAIM_VALUE_CONFLICT
                ),
                new ContradictionAssessment(
                        ContradictionStatus.CONFIRMED,
                        ContradictionReason.EXPLICIT_RECEIPT
                ),
                ContradictionAssessment.unknown()
        );
        assertThat(valid).extracting(ContradictionAssessment::blocksGroundedCompletion)
                .containsExactly(false, false, false, true, true, true);

        for (ContradictionStatus status : ContradictionStatus.values()) {
            assertThatIllegalArgumentException().isThrownBy(() -> new ContradictionAssessment(
                    status,
                    status == ContradictionStatus.NOT_APPLICABLE
                            ? ContradictionReason.EXPLICIT_RECEIPT
                            : ContradictionReason.SINGLE_SOURCE
            ));
        }
    }

    @Test
    void claimNormalizerCoversEveryValueTypeAndMalformedShape() {
        assertThatNullPointerException().isThrownBy(() -> GroundingClaim.normalize(
                null,
                GroundingValueType.TEXT,
                "key",
                "value"
        ));
        assertThatNullPointerException().isThrownBy(() -> GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                null,
                "key",
                "value"
        ));
        assertThatNullPointerException().isThrownBy(() -> GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                GroundingValueType.TEXT,
                "key",
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> normalize(GroundingValueType.TEXT, " "));
        assertThatIllegalArgumentException().isThrownBy(() -> GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                GroundingValueType.TEXT,
                "k".repeat(241),
                "value"
        ));
        assertThatIllegalArgumentException().isThrownBy(() ->
                normalize(GroundingValueType.IDENTIFIER, "not allowed!"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                normalize(GroundingValueType.NUMBER, "not-a-number"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                normalize(GroundingValueType.BOOLEAN, "yes"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                normalize(GroundingValueType.DATE, "not-a-date"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                normalize(GroundingValueType.TEXT, "x".repeat(2001)));

        assertThat(normalize(GroundingValueType.TEXT, " Value ").normalizedValue())
                .isEqualTo("value");
        assertThat(normalize(GroundingValueType.IDENTIFIER, " API/V1:READY ").normalizedValue())
                .isEqualTo("api/v1:ready");
        assertThat(normalize(GroundingValueType.NUMBER, "01.2300").normalizedValue())
                .isEqualTo("1.23");
        assertThat(normalize(GroundingValueType.BOOLEAN, "TRUE").normalizedValue())
                .isEqualTo("true");
        assertThat(normalize(GroundingValueType.BOOLEAN, "false").normalizedValue())
                .isEqualTo("false");
        assertThat(normalize(GroundingValueType.DATE, "2026-07-14T12:00:00Z").normalizedValue())
                .isEqualTo("2026-07-14T12:00:00Z");
        assertThat(normalize(GroundingValueType.DATE, "2026-07-14T15:00:00+03:00").normalizedValue())
                .isEqualTo("2026-07-14T12:00:00Z");
        assertThat(normalize(GroundingValueType.DATE, "2026-07-14").normalizedValue())
                .isEqualTo("2026-07-14");
    }

    @Test
    void groundingAssessmentAndClaimRejectIncompleteOrNonCanonicalContracts() {
        assertThatNullPointerException().isThrownBy(() -> new GroundingAssessment(
                null,
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                0,
                NOW,
                AssessmentOrigin.SERVER_DERIVED
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new GroundingAssessment(
                TrustAssessment.unknown(),
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                -1,
                NOW,
                AssessmentOrigin.SERVER_DERIVED
        ));
        assertThatNullPointerException().isThrownBy(() -> new GroundingAssessment(
                TrustAssessment.unknown(),
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                0,
                null,
                AssessmentOrigin.SERVER_DERIVED
        ));
        assertThatNullPointerException().isThrownBy(() -> new GroundingAssessment(
                TrustAssessment.unknown(),
                FreshnessAssessment.notAssessed(),
                ContradictionAssessment.unknown(),
                0,
                NOW,
                null
        ));
        assertThat(GroundingAssessment.legacyUnknown(NOW).origin())
                .isEqualTo(AssessmentOrigin.LEGACY_BACKFILL);
        assertThat(GroundingAssessment.notAssessed().evidenceCount()).isZero();

        GroundingClaim canonical = normalize(GroundingValueType.TEXT, "value");
        assertThatIllegalArgumentException().isThrownBy(() -> new GroundingClaim(
                canonical.comparisonScope(),
                canonical.valueType(),
                "old-rule",
                canonical.claimKey(),
                canonical.normalizedValue(),
                canonical.fingerprint()
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new GroundingClaim(
                canonical.comparisonScope(),
                canonical.valueType(),
                canonical.normalizationRuleVersion(),
                " Non Canonical ",
                canonical.normalizedValue(),
                canonical.fingerprint()
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new GroundingClaim(
                canonical.comparisonScope(),
                canonical.valueType(),
                canonical.normalizationRuleVersion(),
                canonical.claimKey(),
                " Non Canonical ",
                canonical.fingerprint()
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> new GroundingClaim(
                canonical.comparisonScope(),
                canonical.valueType(),
                canonical.normalizationRuleVersion(),
                canonical.claimKey(),
                canonical.normalizedValue(),
                "invalid"
        ));
    }

    private GroundingClaim normalize(GroundingValueType type, String value) {
        return GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                type,
                "claim-key",
                value
        );
    }
}
