package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityRecommendationService.RecommendationInput;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.SourceEffect;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorQualityRecommendationServiceTest {

    private static final UUID POLICY_ID = UUID.fromString(
        "11111111-1111-4111-8111-111111111111"
    );
    private static final String HASH = "a".repeat(64);
    private final PushEvaluatorQualityRecommendationService service =
        new PushEvaluatorQualityRecommendationService();

    @Test
    void incomparableHasPriorityOverEveryLaterFinding() {
        RecommendationInput input = input(
            ComparisonType.PAIR,
            false,
            false,
            false,
            Map.of(),
            Map.of(),
            List.of(),
            42
        );

        var recommendation = service.recommend(input);

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.INCOMPARABLE);
        assertThat(recommendation.hardBlocked()).isTrue();
    }

    @Test
    void coverageRegressionIsTechnicalBlockBeforeQualityEffect() {
        var baseline = Map.of(
            EvidenceSource.GOLDEN, technical(EvidenceSource.GOLDEN, 1.0, 1.0, 0),
            EvidenceSource.PRODUCTION, technical(EvidenceSource.PRODUCTION, 0.98, 0.98, 0)
        );
        var candidate = Map.of(
            EvidenceSource.GOLDEN, technical(EvidenceSource.GOLDEN, 1.0, 1.0, 0),
            EvidenceSource.PRODUCTION, technical(EvidenceSource.PRODUCTION, 0.97, 0.98, 0)
        );

        var recommendation = service.recommend(input(
            ComparisonType.PAIR,
            true,
            true,
            true,
            baseline,
            candidate,
            List.of(
                effect(EvidenceSource.GOLDEN, -0.10, -0.08, -0.05),
                effect(EvidenceSource.PRODUCTION, 0.02, 0.04, 0.05)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.TECHNICAL_BLOCKED);
        assertThat(recommendation.reasonCodes()).contains("COVERAGE_REGRESSED");
    }

    @Test
    void regressionInGoldenCannotBeMaskedByProductionImprovement() {
        var recommendation = service.recommend(input(
            ComparisonType.PAIR,
            true,
            true,
            true,
            healthyTechnical(),
            healthyTechnical(),
            List.of(
                effect(EvidenceSource.GOLDEN, -0.08, -0.05, -0.03),
                effect(EvidenceSource.PRODUCTION, 0.03, 0.05, 0.08)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.REGRESSION_LIKELY);
    }

    @Test
    void improvementRequiresOtherMandatorySourceToRemainNonInferior() {
        var recommendation = service.recommend(input(
            ComparisonType.PAIR,
            true,
            true,
            true,
            healthyTechnical(),
            healthyTechnical(),
            List.of(
                effect(EvidenceSource.GOLDEN, 0.03, 0.05, 0.08),
                effect(EvidenceSource.PRODUCTION, -0.01, 0.00, 0.01)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.IMPROVEMENT_LIKELY);
    }

    @Test
    void bothSourceEquivalenceYieldsNoMaterialChange() {
        var recommendation = service.recommend(input(
            ComparisonType.PAIR,
            true,
            true,
            true,
            healthyTechnical(),
            healthyTechnical(),
            List.of(
                effect(EvidenceSource.GOLDEN, -0.01, 0.0, 0.01),
                effect(EvidenceSource.PRODUCTION, -0.015, 0.0, 0.015)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.NO_MATERIAL_CHANGE);
    }

    @Test
    void initialBaselineNeverInventsDeltaRecommendation() {
        List<SourceEffect> initialEffects = List.of(
            initialEffect(EvidenceSource.GOLDEN),
            initialEffect(EvidenceSource.PRODUCTION)
        );

        var recommendation = service.recommend(input(
            ComparisonType.INITIAL_BASELINE,
            true,
            true,
            true,
            Map.of(),
            healthyTechnical(),
            initialEffects,
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.INITIAL_BASELINE_READY);
    }

    @Test
    void initialBaselineCrossingFloorIsInsufficientRatherThanReadyOrDelta() {
        var recommendation = service.recommend(input(
            ComparisonType.INITIAL_BASELINE,
            true,
            true,
            true,
            Map.of(),
            healthyTechnical(),
            List.of(
                initialEffect(EvidenceSource.GOLDEN, 0.72, 0.78),
                initialEffect(EvidenceSource.PRODUCTION, 0.80, 0.86)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
        assertThat(recommendation.reasonCodes())
            .containsExactly("ABSOLUTE_FLOOR_NOT_DEMONSTRATED");
        assertThat(recommendation.effects())
            .allSatisfy(effect -> {
                assertThat(effect.delta()).isNull();
                assertThat(effect.deltaInterval().lower()).isNull();
                assertThat(effect.deltaInterval().upper()).isNull();
            });
    }

    @Test
    void initialBaselineConclusiveFloorViolationPrecedesCrossing() {
        var recommendation = service.recommend(input(
            ComparisonType.INITIAL_BASELINE,
            true,
            true,
            true,
            Map.of(),
            healthyTechnical(),
            List.of(
                initialEffect(EvidenceSource.GOLDEN, 0.69, 0.74),
                initialEffect(EvidenceSource.PRODUCTION, 0.80, 0.86)
            ),
            0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.QUALITY_BELOW_FLOOR);
        assertThat(recommendation.reasonCodes()).containsExactly(
            "MANDATORY_SOURCE_QUALITY_BELOW_ABSOLUTE_FLOOR"
        );
    }

    @Test
    void missingProductionDesignCannotApproveOnGoldenOnly() {
        var recommendation = service.recommend(input(
            ComparisonType.PAIR,
            true,
            true,
            true,
            healthyTechnical(),
            healthyTechnical(),
            List.of(effect(EvidenceSource.GOLDEN, -0.01, 0, 0.01)),
            120
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
        assertThat(recommendation.remainingLabels()).isEqualTo(120);
    }

    @Test
    void abstainOrDecisionCoverageGainCannotHideTechnicalDegradation() {
        Map<EvidenceSource, TechnicalObservation> candidate = Map.of(
            EvidenceSource.GOLDEN, technical(EvidenceSource.GOLDEN, 1, 1, 0),
            EvidenceSource.PRODUCTION,
                technical(EvidenceSource.PRODUCTION, 1, 0.90, 0)
        );

        var recommendation = service.recommend(input(
            ComparisonType.PAIR, true, true, true,
            healthyTechnical(), candidate,
            List.of(
                effect(EvidenceSource.GOLDEN, 0.03, 0.05, 0.08),
                effect(EvidenceSource.PRODUCTION, 0.03, 0.05, 0.08)
            ), 0
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.TECHNICAL_BLOCKED);
        assertThat(recommendation.reasonCodes()).contains(
            "DECISION_COVERAGE_BELOW_FLOOR",
            "ABSTAIN_RATE_ABOVE_CEILING"
        );
    }

    @Test
    void lowerIsBetterUsesInvertedRegressionImprovementAndExactBands() {
        var regression = service.recommend(input(
            ComparisonType.PAIR, true, true, true,
            healthyTechnical(), healthyTechnical(),
            List.of(
                lowerEffect(EvidenceSource.GOLDEN, 0.021, 0.03, 0.04),
                lowerEffect(EvidenceSource.PRODUCTION, -0.06, -0.04, -0.021)
            ), 0
        ));
        var improvement = service.recommend(input(
            ComparisonType.PAIR, true, true, true,
            healthyTechnical(), healthyTechnical(),
            List.of(
                lowerEffect(EvidenceSource.GOLDEN, -0.06, -0.04, -0.021),
                lowerEffect(EvidenceSource.PRODUCTION, -0.01, 0, 0.01)
            ), 0
        ));
        var exactEquivalence = service.recommend(input(
            ComparisonType.PAIR, true, true, true,
            healthyTechnical(), healthyTechnical(),
            List.of(
                lowerEffect(EvidenceSource.GOLDEN, -0.02, 0, 0.02),
                lowerEffect(EvidenceSource.PRODUCTION, -0.02, 0, 0.02)
            ), 0
        ));

        assertThat(regression.status())
            .isEqualTo(RecommendationStatus.REGRESSION_LIKELY);
        assertThat(improvement.status())
            .isEqualTo(RecommendationStatus.IMPROVEMENT_LIKELY);
        assertThat(exactEquivalence.status())
            .isEqualTo(RecommendationStatus.NO_MATERIAL_CHANGE);
    }

    @Test
    void labelBlockPrecedesTechnicalAndInsufficientFindings() {
        Map<EvidenceSource, TechnicalObservation> broken = Map.of(
            EvidenceSource.GOLDEN, technical(EvidenceSource.GOLDEN, 0.5, 0.5, 4),
            EvidenceSource.PRODUCTION,
                technical(EvidenceSource.PRODUCTION, 0.5, 0.5, 4)
        );

        var recommendation = service.recommend(input(
            ComparisonType.PAIR, true, false, false,
            healthyTechnical(), broken, List.of(), 500
        ));

        assertThat(recommendation.status())
            .isEqualTo(RecommendationStatus.LABEL_QUALITY_BLOCKED);
    }

    private static RecommendationInput input(
        ComparisonType type,
        boolean comparable,
        boolean labels,
        boolean sufficient,
        Map<EvidenceSource, TechnicalObservation> baseline,
        Map<EvidenceSource, TechnicalObservation> candidate,
        List<SourceEffect> effects,
        int remaining
    ) {
        return new RecommendationInput(
            POLICY_ID,
            type,
            comparable,
            labels,
            sufficient,
            remaining,
            new TechnicalPolicy(
                0.95, 0.95, 0.05,
                0.0, 0.0, 0.0,
                0, 0, Map.of(), false
            ),
            baseline,
            candidate,
            effects,
            HASH
        );
    }

    private static Map<EvidenceSource, TechnicalObservation> healthyTechnical() {
        return Map.of(
            EvidenceSource.GOLDEN, technical(EvidenceSource.GOLDEN, 1, 1, 0),
            EvidenceSource.PRODUCTION, technical(EvidenceSource.PRODUCTION, 1, 1, 0)
        );
    }

    private static TechnicalObservation technical(
        EvidenceSource source,
        double coverage,
        double decisionCoverage,
        int errors
    ) {
        int eligible = 100;
        int evaluated = (int) Math.round(coverage * eligible);
        int decided = (int) Math.round(decisionCoverage * eligible);
        return new TechnicalObservation(
            source,
            eligible,
            evaluated,
            decided,
            eligible - evaluated,
            errors,
            Math.max(0, evaluated - decided),
            coverage,
            decisionCoverage,
            Math.max(0, coverage - decisionCoverage),
            CostAttributionStatus.EXACT,
            Map.of()
        );
    }

    private static SourceEffect effect(
        EvidenceSource source,
        double lower,
        double delta,
        double upper
    ) {
        return new SourceEffect(
            source,
            MetricCode.F1,
            MetricStatus.DEFINED,
            MetricDirection.HIGHER_IS_BETTER,
            0.82,
            0.82 + delta,
            new ConfidenceInterval(0.80 + delta, 0.84 + delta, "BOOTSTRAP"),
            delta,
            new ConfidenceInterval(lower, upper, "PAIRED_BOOTSTRAP"),
            0.75,
            0.02,
            0.02,
            0.02,
            true,
            true
        );
    }

    private static SourceEffect initialEffect(EvidenceSource source) {
        return initialEffect(source, 0.81, 0.87);
    }

    private static SourceEffect initialEffect(
        EvidenceSource source,
        double lower,
        double upper
    ) {
        return new SourceEffect(
            source,
            MetricCode.F1,
            MetricStatus.DEFINED,
            MetricDirection.HIGHER_IS_BETTER,
            null,
            0.84,
            new ConfidenceInterval(lower, upper, "BOOTSTRAP"),
            null,
            ConfidenceInterval.unavailable("NOT_APPLICABLE"),
            0.75,
            0.02,
            0.02,
            0.02,
            true,
            true
        );
    }

    private static SourceEffect lowerEffect(
        EvidenceSource source,
        double lower,
        double delta,
        double upper
    ) {
        return new SourceEffect(
            source, MetricCode.FALSE_NEGATIVE_RATE,
            MetricStatus.DEFINED, MetricDirection.LOWER_IS_BETTER,
            0.10, 0.10 + delta,
            new ConfidenceInterval(0.08 + delta, 0.12 + delta, "BOOTSTRAP"),
            delta, new ConfidenceInterval(lower, upper, "PAIRED_BOOTSTRAP"),
            0.20, 0.02, 0.02, 0.02, true, true
        );
    }
}
