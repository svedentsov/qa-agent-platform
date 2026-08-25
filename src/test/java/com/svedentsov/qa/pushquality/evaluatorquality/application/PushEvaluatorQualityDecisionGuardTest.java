package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionGuard.DecisionRejectedException;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionGuard.DecisionRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.Recommendation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorQualityDecisionGuardTest {

    private static final String HASH = "b".repeat(64);
    private final PushEvaluatorQualityDecisionGuard guard =
        new PushEvaluatorQualityDecisionGuard();

    @Test
    void ordinaryApproverCannotOverrideAnyHardBlock() {
        DecisionRequest request = request(
            RecommendationStatus.TECHNICAL_BLOCKED,
            HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD,
            false,
            "qa-lead",
            4,
            4
        );

        assertThatThrownBy(() -> guard.validate(request))
            .isInstanceOf(DecisionRejectedException.class)
            .hasMessage("HARD_BLOCK_CANNOT_BE_OVERRIDDEN");
    }

    @Test
    void softRegressionNeedsExplicitPermissionSubtypeAndRationale() {
        DecisionRequest denied = request(
            RecommendationStatus.REGRESSION_LIKELY,
            HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD,
            false,
            "qa-lead",
            4,
            4
        );
        DecisionRequest allowed = new DecisionRequest(
            ComparisonStatus.READY,
            ComparisonType.PAIR,
            recommendation(RecommendationStatus.REGRESSION_LIKELY),
            HumanVerdict.APPROVED,
            DecisionSubtype.OVERRIDE,
            "Принят ограниченный риск для canary.",
            "qa-lead",
            "author",
            Set.of("reviewer-a", "reviewer-b", "adjudicator"),
            true,
            HASH,
            4,
            4
        );

        assertThatThrownBy(() -> guard.validate(denied))
            .isInstanceOf(DecisionRejectedException.class)
            .hasMessage("SOFT_REGRESSION_OVERRIDE_PERMISSION_REQUIRED");
        assertThatCode(() -> guard.validate(allowed)).doesNotThrowAnyException();
    }

    @Test
    void authorReviewerAndAdjudicatorCannotApproveOwnEvidence() {
        for (String actor : List.of(
            "author", "reviewer-a", "reviewer-b", "adjudicator"
        )) {
            DecisionRequest request = request(
                RecommendationStatus.NO_MATERIAL_CHANGE,
                HumanVerdict.APPROVED,
                DecisionSubtype.STANDARD,
                false,
                actor,
                4,
                4
            );

            assertThatThrownBy(() -> guard.validate(request))
                .isInstanceOf(DecisionRejectedException.class)
                .hasMessage("SEPARATION_OF_DUTIES_VIOLATION");
        }
    }

    @Test
    void changedBaselineOrContentHashRequiresRebase() {
        DecisionRequest baselineChanged = request(
            RecommendationStatus.NO_MATERIAL_CHANGE,
            HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD,
            false,
            "qa-lead",
            4,
            5
        );
        DecisionRequest contentChanged = new DecisionRequest(
            ComparisonStatus.READY,
            ComparisonType.PAIR,
            recommendation(RecommendationStatus.NO_MATERIAL_CHANGE),
            HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD,
            null,
            "qa-lead",
            "author",
            Set.of("reviewer-a", "reviewer-b", "adjudicator"),
            false,
            "c".repeat(64),
            4,
            4
        );

        assertThatThrownBy(() -> guard.validate(baselineChanged))
            .hasMessage("ACTIVE_BASELINE_CHANGED_REBASE_REQUIRED");
        assertThatThrownBy(() -> guard.validate(contentChanged))
            .hasMessage("COMPARISON_CONTENT_HASH_STALE");
    }

    @Test
    void firstApprovalRequiresInitialSubtypeAndEligibleRecommendation() {
        DecisionRequest wrongSubtype = new DecisionRequest(
            ComparisonStatus.READY,
            ComparisonType.INITIAL_BASELINE,
            recommendation(RecommendationStatus.INITIAL_BASELINE_READY),
            HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD,
            null,
            "qa-lead",
            "author",
            Set.of("reviewer-a", "reviewer-b", "adjudicator"),
            false,
            HASH,
            0,
            0
        );
        DecisionRequest allowed = new DecisionRequest(
            ComparisonStatus.READY,
            ComparisonType.INITIAL_BASELINE,
            recommendation(RecommendationStatus.INITIAL_BASELINE_READY),
            HumanVerdict.APPROVED,
            DecisionSubtype.INITIAL_BASELINE,
            null,
            "qa-lead",
            "author",
            Set.of("reviewer-a", "reviewer-b", "adjudicator"),
            false,
            HASH,
            0,
            0
        );

        assertThatThrownBy(() -> guard.validate(wrongSubtype))
            .hasMessage("INITIAL_BASELINE_SUBTYPE_REQUIRED");
        assertThatCode(() -> guard.validate(allowed)).doesNotThrowAnyException();
    }

    private static DecisionRequest request(
        RecommendationStatus status,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        boolean canOverride,
        String actor,
        long comparisonBaselineRevision,
        long currentBaselineRevision
    ) {
        return new DecisionRequest(
            ComparisonStatus.READY,
            ComparisonType.PAIR,
            recommendation(status),
            verdict,
            subtype,
            null,
            actor,
            "author",
            Set.of("reviewer-a", "reviewer-b", "adjudicator"),
            canOverride,
            HASH,
            comparisonBaselineRevision,
            currentBaselineRevision
        );
    }

    private static Recommendation recommendation(RecommendationStatus status) {
        return new Recommendation(
            status,
            UUID.fromString("22222222-2222-4222-8222-222222222222"),
            List.of(status.name()),
            List.of(),
            List.of(),
            0,
            HASH
        );
    }
}
