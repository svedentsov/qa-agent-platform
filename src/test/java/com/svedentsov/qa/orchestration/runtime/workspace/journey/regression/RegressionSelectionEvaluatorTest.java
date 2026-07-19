package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

class RegressionSelectionEvaluatorTest {

    @Test
    void measuresRecallAndPrecisionAgainstConfiguredTargets() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        properties.setMinimumRecallBasisPoints(6_000);
        properties.setMinimumPrecisionBasisPoints(6_000);
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        RegressionPlan plan = readyPlan(diff, properties);
        SelectionOracle oracle = RegressionTestFixtures.oracle(
            diff,
            Set.of("test:a", "test:b", "test:d"),
            Set.of("test:a", "test:b", "test:c", "test:d"),
            true
        );

        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(properties)
            .evaluate(plan, Optional.of(oracle));

        assertThat(evaluation.status()).isEqualTo(EvaluationStatus.PASSED);
        assertThat(evaluation.recall()).isEqualTo(MetricValue.measured(6_666));
        assertThat(evaluation.precision()).isEqualTo(MetricValue.measured(6_666));
        assertThat(evaluation.truePositives()).isEqualTo(2);
        assertThat(evaluation.falsePositives()).isEqualTo(1);
        assertThat(evaluation.falseNegatives()).isEqualTo(1);
        assertThat(evaluation.evaluationHash()).isEqualTo(RegressionHashing.evaluationHash(evaluation));
    }

    @Test
    void reportsNotEvaluatedInsteadOfInventingMetricsWithoutAnOracle() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);

        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(properties)
            .evaluate(readyPlan(diff, properties), Optional.empty());

        assertThat(evaluation.status()).isEqualTo(EvaluationStatus.NOT_EVALUATED);
        assertThat(evaluation.reasonCode()).isEqualTo("ORACLE_MISSING");
        assertThat(evaluation.recall().evaluated()).isFalse();
        assertThat(evaluation.precision().evaluated()).isFalse();
    }

    @Test
    void reportsNotEvaluatedForAnUnverifiedOracle() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        SelectionOracle oracle = RegressionTestFixtures.oracle(
            diff,
            Set.of("test:a"),
            Set.of("test:a", "test:b", "test:c"),
            false
        );

        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(properties)
            .evaluate(readyPlan(diff, properties), Optional.of(oracle));

        assertThat(evaluation.status()).isEqualTo(EvaluationStatus.NOT_EVALUATED);
        assertThat(evaluation.reasonCode()).isEqualTo("ORACLE_EVIDENCE_MISSING");
    }

    private RegressionPlan readyPlan(DiffSnapshot diff, RegressionJourneyProperties properties) {
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        List<AffectedTest> tests = List.of(
            RegressionTestFixtures.test(
                "test:a", RiskLevel.CRITICAL, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
            ),
            RegressionTestFixtures.test(
                "test:b", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
            ),
            RegressionTestFixtures.test(
                "test:c", RiskLevel.MEDIUM, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
            )
        );
        AffectedTestSet affected = RegressionTestFixtures.affected(diff, impact, tests, List.of());
        return new RegressionSuitePrioritizer(properties).prioritize(diff, impact, affected);
    }
}
