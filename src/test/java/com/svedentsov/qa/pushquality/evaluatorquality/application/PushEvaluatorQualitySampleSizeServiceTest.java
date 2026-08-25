package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.MandatorySliceFloor;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySampleSizeService.PilotSnapshot;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PilotJointCell;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorQualitySampleSizeServiceTest {

    private final PushEvaluatorQualitySampleSizeService service =
        new PushEvaluatorQualitySampleSizeService();

    @Test
    void takesMaximumAcrossPolicyMetricsAndReplaysFromFrozenPilot() {
        PilotSnapshot pilot = pilot();

        var first = service.calculate(policy(), pilot);
        var replay = service.calculate(policy(), pilot);

        assertThat(first).isEqualTo(replay);
        assertThat(first.perMetric()).containsOnlyKeys(
            MetricCode.PRECISION, MetricCode.RECALL
        );
        assertThat(first.perMetric().get(MetricCode.PRECISION).method())
            .contains("JOINT_CELL_MONTE_CARLO");
        assertThat(first.perMetric().get(MetricCode.RECALL).method())
            .contains("MCNEMAR");
        assertThat(first.target()).isEqualTo(first.perMetric().values().stream()
            .mapToInt(value -> value.target()).max().orElseThrow());
        assertThat(first.remaining()).isEqualTo(
            Math.max(0, first.target() - pilot.observed())
        );
    }

    @Test
    void mandatorySliceTargetIsIncludedInFleetTarget() {
        PolicyDraft base = policy();
        MetricThreshold sliceThreshold = threshold(MetricCode.RECALL);
        PolicyDraft sliced = new PolicyDraft(
            base.taskType(), base.riskMode(), base.primaryMetric(),
            base.guardMetrics(), base.requiredSources(), base.outcomeMapping(),
            base.thresholds(), base.technicalPolicy(), base.statisticalPolicy(),
            List.of(new MandatorySliceFloor(
                "locale_ru", Set.of(EvidenceSource.PRODUCTION),
                MetricCode.RECALL, sliceThreshold, 0.05
            ))
        );
        PilotSnapshot pilot = new PilotSnapshot(
            1.2, 0.90, 1_000, 746_002L,
            List.of(
                new PilotJointCell(
                    "locale_ru", true, PredictedClass.POSITIVE,
                    PredictedClass.POSITIVE, 20
                ),
                new PilotJointCell(
                    "locale_ru", true, PredictedClass.NEGATIVE,
                    PredictedClass.POSITIVE, 5
                ),
                new PilotJointCell(
                    "locale_ru", false, PredictedClass.NEGATIVE,
                    PredictedClass.NEGATIVE, 25
                ),
                new PilotJointCell(
                    "other", true, PredictedClass.POSITIVE,
                    PredictedClass.POSITIVE, 20
                ),
                new PilotJointCell(
                    "other", true, PredictedClass.NEGATIVE,
                    PredictedClass.POSITIVE, 5
                ),
                new PilotJointCell(
                    "other", false, PredictedClass.NEGATIVE,
                    PredictedClass.NEGATIVE, 25
                )
            )
        );

        var result = service.calculate(sliced, pilot);

        assertThat(result.perMandatorySlice())
            .containsOnlyKeys("PRODUCTION:locale_ru:RECALL");
        assertThat(result.target()).isEqualTo(
            java.util.stream.Stream.concat(
                    result.perMetric().values().stream(),
                    result.perMandatorySlice().values().stream()
                )
                .mapToInt(value -> value.target()).max().orElseThrow()
        );
        assertThat(result.target())
            .isGreaterThanOrEqualTo(result.perMetric().get(
                MetricCode.RECALL
            ).target());
    }

    @Test
    void initialBaselineUsesOneSampleAbsoluteFloorWithoutBaselineCells() {
        PilotSnapshot pilot = new PilotSnapshot(
            ComparisonType.INITIAL_BASELINE, 1.1, 0.92, 1_000, 752_001L,
            List.of(
                new PilotJointCell(
                    "ALL", true, null, PredictedClass.POSITIVE, 44
                ),
                new PilotJointCell(
                    "ALL", true, null, PredictedClass.NEGATIVE, 6
                ),
                new PilotJointCell(
                    "ALL", false, null, PredictedClass.POSITIVE, 4
                ),
                new PilotJointCell(
                    "ALL", false, null, PredictedClass.NEGATIVE, 46
                )
            )
        );

        var first = service.calculate(policy(), pilot);
        var replay = service.calculate(policy(), pilot);

        assertThat(first).isEqualTo(replay);
        assertThat(first.methodVersion()).contains("INITIAL_BASELINE");
        assertThat(first.perMetric().values())
            .allSatisfy(target -> assertThat(target.method())
                .startsWith("INITIAL_BASELINE_ONE_SAMPLE_ABSOLUTE_FLOOR"));
        assertThat(first.target()).isPositive();
        assertThat(first.remaining())
            .isEqualTo(Math.max(0, first.target() - 100));
    }

    @Test
    void liveThirtyItemNumericPilotProducesAnOperationalTarget() {
        List<MetricCode> guards = List.of(
            MetricCode.PRECISION,
            MetricCode.RECALL,
            MetricCode.FALSE_POSITIVE_RATE,
            MetricCode.FALSE_NEGATIVE_RATE
        );
        Map<MetricCode, MetricThreshold> thresholds = new java.util.LinkedHashMap<>();
        Map<MetricCode, Double> mdes = new java.util.LinkedHashMap<>();
        java.util.stream.Stream.concat(
            java.util.stream.Stream.of(MetricCode.F1), guards.stream()
        ).forEach(metric -> {
            double floor = metric == MetricCode.FALSE_POSITIVE_RATE
                || metric == MetricCode.FALSE_NEGATIVE_RATE ? 0.25 : 0.70;
            thresholds.put(metric, new MetricThreshold(
                metric, floor, 0.05, 0.05, 0.03, 0.05, 20, 10
            ));
            mdes.put(metric, 0.05);
        });
        PolicyDraft policy = new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1, guards,
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "NEGATIVE", "WARN", "POSITIVE",
                "REVIEW", "POSITIVE", "BLOCK", "POSITIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.copyOf(thresholds),
            new TechnicalPolicy(
                0.95, 0.95, 0.05, 0.02, 0.02, 0.02,
                0, 0, Map.of(), true
            ),
            new StatisticalPolicy(
                0.05, 0.95, 0.80, 10_000, 75_203_301L,
                0.80, 0.05, Map.copyOf(mdes)
            )
        );
        PilotSnapshot pilot = new PilotSnapshot(
            ComparisonType.INITIAL_BASELINE, 1.0, 0.95, 10_000, 75_203_301L,
            List.of(
                new PilotJointCell("ALL", true, null, PredictedClass.POSITIVE, 13),
                new PilotJointCell("ALL", true, null, PredictedClass.NEGATIVE, 7),
                new PilotJointCell("ALL", false, null, PredictedClass.POSITIVE, 1),
                new PilotJointCell("ALL", false, null, PredictedClass.NEGATIVE, 9)
            )
        );

        var target = service.calculate(policy, pilot);

        assertThat(target.observed()).isEqualTo(30);
        assertThat(target.target()).isBetween(31, 100_000);
        assertThat(target.perMetric()).containsOnlyKeys(
            MetricCode.F1,
            MetricCode.PRECISION,
            MetricCode.RECALL,
            MetricCode.FALSE_POSITIVE_RATE,
            MetricCode.FALSE_NEGATIVE_RATE
        );
    }

    @Test
    void pilotModeRejectsTheWrongBaselineShape() {
        PilotJointCell withoutBaseline = new PilotJointCell(
            "ALL", true, null, PredictedClass.POSITIVE, 20
        );
        PilotJointCell withBaseline = new PilotJointCell(
            "ALL", true, PredictedClass.POSITIVE,
            PredictedClass.POSITIVE, 20
        );

        assertThatThrownBy(() -> new PilotSnapshot(
            ComparisonType.PAIR, 1, 1, 1_000, 1L,
            List.of(withoutBaseline)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("PAIR pilot requires");
        assertThatThrownBy(() -> new PilotSnapshot(
            ComparisonType.INITIAL_BASELINE, 1, 1, 1_000, 1L,
            List.of(withBaseline)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("forbids baseline");
    }

    private static PilotSnapshot pilot() {
        return new PilotSnapshot(1.2, 0.90, 1_000, 746_001L, List.of(
            cell(true, PredictedClass.POSITIVE, PredictedClass.POSITIVE, 50),
            cell(true, PredictedClass.NEGATIVE, PredictedClass.POSITIVE, 10),
            cell(true, PredictedClass.POSITIVE, PredictedClass.NEGATIVE, 5),
            cell(false, PredictedClass.POSITIVE, PredictedClass.NEGATIVE, 10),
            cell(false, PredictedClass.NEGATIVE, PredictedClass.POSITIVE, 5),
            cell(false, PredictedClass.NEGATIVE, PredictedClass.NEGATIVE, 20)
        ));
    }

    private static PilotJointCell cell(
        boolean oracle,
        PredictedClass baseline,
        PredictedClass candidate,
        int count
    ) {
        return new PilotJointCell(oracle, baseline, candidate, count);
    }

    private static PolicyDraft policy() {
        MetricThreshold precision = threshold(MetricCode.PRECISION);
        MetricThreshold recall = threshold(MetricCode.RECALL);
        return new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.PRECISION,
            List.of(MetricCode.RECALL),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "POSITIVE", "WARN", "NEGATIVE",
                "REVIEW", "NEGATIVE", "BLOCK", "NEGATIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(
                MetricCode.PRECISION, precision,
                MetricCode.RECALL, recall
            ),
            new TechnicalPolicy(
                0.95, 0.90, 0.10, 0.0, 0.0, 0.0,
                0, 0, Map.of(), false
            ),
            new StatisticalPolicy(
                0.05, 0.95, 0.80, 1_000, 746_001L,
                0.80, 0.05,
                Map.of(MetricCode.PRECISION, 0.05, MetricCode.RECALL, 0.05)
            )
        );
    }

    private static MetricThreshold threshold(MetricCode metric) {
        return new MetricThreshold(
            metric, 0.60, 0.05, 0.05, 0.10, 0.05, 10, 10
        );
    }
}
