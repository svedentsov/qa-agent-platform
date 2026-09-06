package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.BinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PairedBinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PairedCorrectness;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PilotJointCell;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PushEvaluatorQualityStatisticsTest {

    private final PushEvaluatorQualityStatistics statistics =
        new PushEvaluatorQualityStatistics();

    @Test
    void zeroDenominatorIsUndefinedAndCannotCarryFalseZero() {
        MetricEstimateV2 estimate = statistics.proportion(
            MetricCode.PRECISION,
            MetricDirection.HIGHER_IS_BETTER,
            0,
            0,
            0.95
        );

        assertThat(estimate.status()).isEqualTo(MetricStatus.UNDEFINED);
        assertThat(estimate.value()).isNull();
        assertThat(estimate.reasonCode()).isEqualTo("ZERO_DENOMINATOR");
        assertThatThrownBy(() -> new MetricEstimateV2(
            MetricCode.PRECISION,
            MetricDirection.HIGHER_IS_BETTER,
            MetricStatus.UNDEFINED,
            0.0,
            0.0,
            0.0,
            0,
            null,
            0.95,
            ConfidenceInterval.unavailable("NOT_COMPUTED"),
            false,
            null,
            null,
            null,
            "ZERO_DENOMINATOR"
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("cannot carry a numeric value");
    }

    @Test
    void qualityScoresExcludeMissingAndErrorsWhileTechnicalRatesKeepThem() {
        var observations = List.of(
            new BinaryObservation("1", true, PredictedClass.POSITIVE),
            new BinaryObservation("2", true, PredictedClass.NEGATIVE),
            new BinaryObservation("3", false, PredictedClass.NEGATIVE),
            new BinaryObservation("4", false, PredictedClass.POSITIVE),
            new BinaryObservation("5", true, PredictedClass.ABSTAIN),
            new BinaryObservation("6", false, PredictedClass.MISSING),
            new BinaryObservation("7", false, PredictedClass.ERROR)
        );

        var matrix = statistics.confusionMatrix(observations);
        var metrics = statistics.binaryMetrics(matrix, 0.95);

        assertThat(matrix.truePositive()).isEqualTo(1);
        assertThat(matrix.falsePositive()).isEqualTo(1);
        assertThat(matrix.trueNegative()).isEqualTo(1);
        assertThat(matrix.falseNegative()).isEqualTo(1);
        assertThat(matrix.abstained()).isEqualTo(1);
        assertThat(matrix.missing()).isEqualTo(1);
        assertThat(matrix.errors()).isEqualTo(1);
        assertThat(metrics.get(MetricCode.ACCURACY).value()).isEqualTo(2.0 / 5.0);
        assertThat(metrics.get(MetricCode.DECISION_COVERAGE).value())
            .isEqualTo(4.0 / 7.0);
        assertThat(metrics.get(MetricCode.ABSTAIN_RATE).value())
            .isEqualTo(1.0 / 7.0);
        assertThat(metrics.get(MetricCode.RECALL).value())
            .isEqualTo(1.0 / 3.0);
        assertThat(metrics.get(MetricCode.FALSE_NEGATIVE_RATE).value())
            .isEqualTo(2.0 / 3.0);
        assertThat(metrics.get(MetricCode.F1).value()).isEqualTo(0.4);
    }

    @Test
    void missingAndErrorsDoNotBecomeZeroScoresForEitherOracleClass() {
        var observations = List.of(
            new BinaryObservation("1", true, PredictedClass.POSITIVE),
            new BinaryObservation("2", false, PredictedClass.NEGATIVE),
            new BinaryObservation("3", true, PredictedClass.MISSING),
            new BinaryObservation("4", true, PredictedClass.ERROR)
        );

        var metrics = statistics.binaryMetrics(
            statistics.confusionMatrix(observations), 0.95
        );

        assertThat(metrics.get(MetricCode.ACCURACY).value()).isEqualTo(1.0);
        assertThat(metrics.get(MetricCode.ACCURACY).denominator()).isEqualTo(2.0);
        assertThat(metrics.get(MetricCode.RECALL).value()).isEqualTo(1.0);
        assertThat(metrics.get(MetricCode.RECALL).denominator()).isEqualTo(1.0);
        assertThat(metrics.get(MetricCode.COVERAGE).value()).isEqualTo(0.5);
        assertThat(metrics.get(MetricCode.MISSING_RATE).value()).isEqualTo(0.25);
        assertThat(metrics.get(MetricCode.ERROR_RATE).value()).isEqualTo(0.25);
    }

    @Test
    void weightedQualityScoresAndSampleSizeExcludeMissingAndErrors() {
        List<BinaryObservation> observations = List.of(
            new BinaryObservation(
                "1", true, PredictedClass.POSITIVE, 2.0, "A", "campaign-1"
            ),
            new BinaryObservation(
                "2", true, PredictedClass.POSITIVE, 2.0, "A", "campaign-2"
            ),
            new BinaryObservation(
                "3", true, PredictedClass.MISSING, 50.0, "B", "campaign-3"
            ),
            new BinaryObservation(
                "4", true, PredictedClass.ERROR, 50.0, "B", "campaign-4"
            )
        );

        var metrics = statistics.weightedBinaryMetrics(
            observations, 0.95, 500, 73_119L, "a".repeat(64)
        );

        assertThat(metrics.get(MetricCode.ACCURACY).value()).isEqualTo(1.0);
        assertThat(metrics.get(MetricCode.ACCURACY).denominator()).isEqualTo(4.0);
        assertThat(metrics.get(MetricCode.ACCURACY).sampleSize()).isEqualTo(2);
        assertThat(metrics.get(MetricCode.RECALL).value()).isEqualTo(1.0);
        assertThat(metrics.get(MetricCode.COVERAGE).value()).isEqualTo(4.0 / 104.0);
        assertThat(metrics.get(MetricCode.COVERAGE).sampleSize()).isEqualTo(4);
        assertThat(metrics.get(MetricCode.MISSING_RATE).value()).isEqualTo(50.0 / 104.0);
        assertThat(metrics.get(MetricCode.ERROR_RATE).value()).isEqualTo(50.0 / 104.0);
    }

    @Test
    void fBetaUsesExplicitRiskWeightAndKeepsCountsAndDenominator() {
        var matrix = statistics.confusionMatrix(List.of(
            new BinaryObservation("1", true, PredictedClass.POSITIVE),
            new BinaryObservation("2", true, PredictedClass.NEGATIVE),
            new BinaryObservation("3", true, PredictedClass.ABSTAIN),
            new BinaryObservation("4", false, PredictedClass.POSITIVE),
            new BinaryObservation("5", false, PredictedClass.NEGATIVE)
        ));

        var fnSensitive = statistics.binaryMetrics(matrix, 0.95, 2.0)
            .get(MetricCode.F_BETA);
        var fpSensitive = statistics.binaryMetrics(matrix, 0.95, 0.5)
            .get(MetricCode.F_BETA);

        assertThat(fnSensitive.numerator()).isEqualTo(5.0);
        assertThat(fnSensitive.denominator()).isEqualTo(14.0);
        assertThat(fnSensitive.value()).isCloseTo(5.0 / 14.0, within(1e-12));
        assertThat(fpSensitive.numerator()).isEqualTo(1.25);
        assertThat(fpSensitive.denominator()).isEqualTo(2.75);
        assertThat(fpSensitive.value()).isCloseTo(1.25 / 2.75, within(1e-12));
        assertThat(statistics.binaryMetrics(matrix, 0.95))
            .doesNotContainKey(MetricCode.F_BETA);
    }

    @Test
    void productionMetricsPublishStratifiedPsuEssUsedByClusterBootstrap() {
        List<BinaryObservation> observations = List.of(
            new BinaryObservation(
                "1", true, PredictedClass.POSITIVE, 2.0, "A", "campaign-1"
            ),
            new BinaryObservation(
                "2", false, PredictedClass.NEGATIVE, 2.0, "A", "campaign-1"
            ),
            new BinaryObservation(
                "3", true, PredictedClass.NEGATIVE, 4.0, "B", "campaign-2"
            ),
            new BinaryObservation(
                "4", false, PredictedClass.ABSTAIN, 4.0, "B", "campaign-3"
            )
        );

        var first = statistics.weightedBinaryMetrics(
            observations, 0.95, 1_000, 912_731L, "a".repeat(64)
        );
        var second = statistics.weightedBinaryMetrics(
            observations, 0.95, 1_000, 912_731L, "a".repeat(64)
        );

        assertThat(first).isEqualTo(second);
        assertThat(first.get(MetricCode.ACCURACY).weighted()).isTrue();
        assertThat(first.get(MetricCode.ACCURACY).value())
            .isEqualTo(4.0 / 12.0);
        assertThat(first.get(MetricCode.RECALL).value())
            .isEqualTo(2.0 / 6.0);
        assertThat(first.get(MetricCode.ACCURACY).effectiveSampleSize())
            .as("one PSU in stratum A plus two equally weighted PSUs in B")
            .isEqualTo(3.0);
        assertThat(first.get(MetricCode.ACCURACY).effectiveSampleSize())
            .as("must not publish the item-weight Kish ESS of 3.6")
            .isNotEqualTo(3.6);
        assertThat(first.get(MetricCode.ACCURACY).confidenceInterval().method())
            .isEqualTo("STRATIFIED_PSU_PERCENTILE_BOOTSTRAP");
        assertThat(first.get(MetricCode.ACCURACY).varianceMethod())
            .isEqualTo("STRATIFIED_PSU_PERCENTILE_BOOTSTRAP_V2");
    }

    @Test
    void goldenF1HasDeterministicUsableBootstrapInterval() {
        List<BinaryObservation> observations = List.of(
            new BinaryObservation(
                "1", true, PredictedClass.POSITIVE,
                1.0, "ALL", "campaign-1"
            ),
            new BinaryObservation(
                "2", false, PredictedClass.NEGATIVE,
                1.0, "ALL", "campaign-1"
            ),
            new BinaryObservation(
                "3", true, PredictedClass.POSITIVE,
                1.0, "ALL", "campaign-2"
            ),
            new BinaryObservation(
                "4", false, PredictedClass.POSITIVE,
                1.0, "ALL", "campaign-2"
            )
        );

        var first = statistics.unweightedBinaryMetrics(
            observations, 0.95, 1_000, 817_731L, 1.0
        ).get(MetricCode.F1);
        var second = statistics.unweightedBinaryMetrics(
            observations, 0.95, 1_000, 817_731L, 1.0
        ).get(MetricCode.F1);

        assertThat(first).isEqualTo(second);
        assertThat(first.status()).isEqualTo(MetricStatus.DEFINED);
        assertThat(first.weighted()).isFalse();
        assertThat(first.confidenceInterval().lower()).isNotNull();
        assertThat(first.confidenceInterval().upper()).isNotNull();
        assertThat(first.confidenceInterval().method())
            .isEqualTo("UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP");
    }

    @Test
    void goldenF1KeepsSufficiencyClosedWhenBootstrapOftenHasNoPositiveClass() {
        List<BinaryObservation> sparsePositiveClass =
            java.util.stream.IntStream.range(0, 100)
                .mapToObj(index -> new BinaryObservation(
                    Integer.toString(index), index == 0,
                    index == 0
                        ? PredictedClass.POSITIVE : PredictedClass.NEGATIVE,
                    1.0, "ALL", Integer.toString(index)
                ))
                .toList();

        MetricEstimateV2 f1 = statistics.unweightedBinaryMetrics(
            sparsePositiveClass, 0.95, 1_000, 817_732L, 1.0
        ).get(MetricCode.F1);

        assertThat(f1.status())
            .isEqualTo(MetricStatus.INSUFFICIENT_EVIDENCE);
        assertThat(f1.value()).isNull();
        assertThat(f1.reasonCode())
            .isEqualTo("TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS");
    }

    @Test
    void exactMcnemarUsesOnlyDiscordantPairs() {
        var result = statistics.mcnemarExact(List.of(
            pair("1", true, false),
            pair("2", true, false),
            pair("3", true, false),
            pair("4", false, true),
            pair("5", true, true),
            pair("6", false, false)
        ));

        assertThat(result.baselineOnlyCorrect()).isEqualTo(3);
        assertThat(result.candidateOnlyCorrect()).isEqualTo(1);
        assertThat(result.pValue()).isBetween(0.0, 1.0);
        assertThat(result.method()).isEqualTo("MCNEMAR_EXACT_BINOMIAL");
    }

    @Test
    void pairedBootstrapIsDeterministicForImmutableInputsAndSeed() {
        List<PairedCorrectness> pairs = List.of(
            pair("1", true, true), pair("2", true, false),
            pair("3", false, true), pair("4", false, true),
            pair("5", true, true), pair("6", false, false)
        );

        var first = statistics.pairedAccuracyBootstrap(
            pairs, 1_000, 0.95, 731_992L
        );
        var second = statistics.pairedAccuracyBootstrap(
            pairs, 1_000, 0.95, 731_992L
        );

        assertThat(first).isEqualTo(second);
        assertThat(first.status()).isEqualTo(MetricStatus.DEFINED);
        assertThat(first.pointEstimate()).isCloseTo(1.0 / 6.0, within(1e-12));
        assertThat(first.rngAlgorithm()).isEqualTo(
            "java.util.SplittableRandom-v1"
        );
    }

    @Test
    void pairedMetricBootstrapPreservesOracleAndUnresolvedPredictions() {
        List<PairedBinaryObservation> pairs = List.of(
            binaryPair("1", true, PredictedClass.POSITIVE,
                PredictedClass.POSITIVE, "campaign-1"),
            binaryPair("2", true, PredictedClass.POSITIVE,
                PredictedClass.ABSTAIN, "campaign-2"),
            binaryPair("3", false, PredictedClass.POSITIVE,
                PredictedClass.NEGATIVE, "campaign-1"),
            binaryPair("4", false, PredictedClass.NEGATIVE,
                PredictedClass.NEGATIVE, "campaign-2")
        );

        var first = statistics.pairedMetricBootstrap(
            pairs, MetricCode.F1, 1_000, 0.95, 811_729L
        );
        var second = statistics.pairedMetricBootstrap(
            pairs, MetricCode.F1, 1_000, 0.95, 811_729L
        );

        assertThat(first).isEqualTo(second);
        assertThat(first.status()).isEqualTo(MetricStatus.DEFINED);
        assertThat(first.pointEstimate()).isCloseTo(
            (2.0 / 3.0) - 0.8,
            within(1e-12)
        );
        assertThat(first.confidenceInterval().method())
            .isEqualTo("STRATIFIED_PSU_PAIRED_PERCENTILE_BOOTSTRAP");
    }

    @Test
    void moreThanOnePercentUndefinedBootstrapReplicationsAreInsufficient() {
        List<PairedBinaryObservation> sparsePredictedPositives =
            java.util.stream.IntStream.range(0, 100)
                .mapToObj(index -> new PairedBinaryObservation(
                    Integer.toString(index), index == 0,
                    index == 0 ? PredictedClass.POSITIVE : PredictedClass.NEGATIVE,
                    index == 0 ? PredictedClass.POSITIVE : PredictedClass.NEGATIVE,
                    1.0, "ALL", Integer.toString(index)
                )).toList();

        var result = statistics.pairedMetricBootstrap(
            sparsePredictedPositives, MetricCode.PRECISION,
            1_000, 0.95, 746_002L
        );

        assertThat(result.status()).isEqualTo(MetricStatus.INSUFFICIENT_EVIDENCE);
        assertThat(result.undefinedReplications()).isGreaterThan(10);
        assertThat(result.reasonCode())
            .isEqualTo("TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS");
    }

    @Test
    void pairedFBetaBootstrapUsesThePolicyBetaDeterministically() {
        List<PairedBinaryObservation> pairs = List.of(
            binaryPair("1", true, PredictedClass.POSITIVE,
                PredictedClass.POSITIVE, "campaign-1"),
            binaryPair("2", true, PredictedClass.POSITIVE,
                PredictedClass.ABSTAIN, "campaign-2"),
            binaryPair("3", false, PredictedClass.POSITIVE,
                PredictedClass.NEGATIVE, "campaign-1"),
            binaryPair("4", false, PredictedClass.NEGATIVE,
                PredictedClass.NEGATIVE, "campaign-2")
        );

        var first = statistics.pairedMetricBootstrap(
            pairs, MetricCode.F_BETA, 1_000, 0.95, 811_730L, 2.0
        );
        var second = statistics.pairedMetricBootstrap(
            pairs, MetricCode.F_BETA, 1_000, 0.95, 811_730L, 2.0
        );

        assertThat(first).isEqualTo(second);
        assertThat(first.status()).isEqualTo(MetricStatus.DEFINED);
        assertThat(first.pointEstimate()).isCloseTo(-35.0 / 99.0, within(1e-12));
        assertThatThrownBy(() -> statistics.pairedMetricBootstrap(
            pairs, MetricCode.F_BETA, 1_000, 0.95, 811_730L
        )).hasMessageContaining("explicit beta");
    }

    @Test
    void sampleSizeComesFromPilotMdePowerAndDesignEffectNotMagicUiNumber() {
        var optimistic = statistics.pairedSampleSizeTarget(
            80, 0.80, 0.12, 0.05, 0.05, 0.80, 1.0, 0.95
        );
        var clustered = statistics.pairedSampleSizeTarget(
            80, 0.80, 0.12, 0.05, 0.05, 0.90, 1.8, 0.80
        );

        assertThat(optimistic.target()).isGreaterThan(80);
        assertThat(clustered.target()).isGreaterThan(optimistic.target());
        assertThat(clustered.remaining())
            .isEqualTo(clustered.target() - clustered.observed());
    }

    @Test
    void nonlinearPrecisionTargetUsesDeterministicJointCellMonteCarlo() {
        List<PilotJointCell> pilot = List.of(
            new PilotJointCell(true, PredictedClass.POSITIVE,
                PredictedClass.POSITIVE, 50),
            new PilotJointCell(true, PredictedClass.NEGATIVE,
                PredictedClass.POSITIVE, 10),
            new PilotJointCell(true, PredictedClass.POSITIVE,
                PredictedClass.NEGATIVE, 5),
            new PilotJointCell(false, PredictedClass.POSITIVE,
                PredictedClass.NEGATIVE, 10),
            new PilotJointCell(false, PredictedClass.NEGATIVE,
                PredictedClass.POSITIVE, 5),
            new PilotJointCell(false, PredictedClass.NEGATIVE,
                PredictedClass.NEGATIVE, 20)
        );

        var narrow = statistics.monteCarloPairedMetricSampleSizeTarget(
            100, MetricCode.PRECISION, pilot, 0.05,
            0.05, 0.80, 1.2, 0.90, 1_000, 73_546L, 1.0
        );
        var replay = statistics.monteCarloPairedMetricSampleSizeTarget(
            100, MetricCode.PRECISION, pilot, 0.05,
            0.05, 0.80, 1.2, 0.90, 1_000, 73_546L, 1.0
        );
        var wide = statistics.monteCarloPairedMetricSampleSizeTarget(
            100, MetricCode.PRECISION, pilot, 0.10,
            0.05, 0.80, 1.2, 0.90, 1_000, 73_546L, 1.0
        );

        assertThat(narrow).isEqualTo(replay);
        assertThat(narrow.target()).isGreaterThan(wide.target());
        assertThat(narrow.method()).contains("JOINT_CELL_MONTE_CARLO");
    }

    @Test
    void benjaminiHochbergIsMonotoneAndPreservesFleetKeys() {
        Map<String, Double> adjusted = statistics.benjaminiHochberg(
            new java.util.LinkedHashMap<>(Map.of(
                "A", 0.001,
                "B", 0.04,
                "C", 0.02,
                "D", 0.50
            ))
        );

        assertThat(adjusted).containsOnlyKeys("A", "B", "C", "D");
        assertThat(adjusted.get("A")).isLessThanOrEqualTo(adjusted.get("C"));
        assertThat(adjusted.get("C")).isLessThanOrEqualTo(adjusted.get("B"));
        assertThat(adjusted.get("B")).isLessThanOrEqualTo(adjusted.get("D"));
        assertThat(adjusted.values()).allMatch(value -> value >= 0 && value <= 1);
    }

    @Test
    void nominalReliabilityKeepsPreAdjudicationAgreementIndependent() {
        var reliable = statistics.krippendorffNominal(List.of(
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("BLOCK", "BLOCK"),
            List.of("PASS", "PASS"),
            List.of("PASS", "BLOCK")
        ), 1_000, 0.95, 42L);

        assertThat(reliable.status()).isEqualTo(MetricStatus.DEFINED);
        assertThat(reliable.alpha()).isBetween(-1.0, 1.0);
        assertThat(reliable.confidenceInterval().method())
            .isEqualTo("PAIRED_UNIT_BOOTSTRAP");
    }

    @Test
    void weightedEstimateFailsClosedWhenInclusionWeightIsLost() {
        var result = statistics.weightedMean(
            List.of(1.0, 0.0),
            java.util.Arrays.asList(2.0, null)
        );

        assertThat(result.status())
            .isEqualTo(MetricStatus.INSUFFICIENT_EVIDENCE);
        assertThat(result.value()).isNull();
        assertThat(result.reasonCode())
            .isEqualTo("INVALID_OR_MISSING_INCLUSION_WEIGHT");
    }

    @Test
    void canonicalSnapshotNormalizesUnicodeNumbersAndMapOrder() {
        PushEvaluatorQualityCanonicalizer canonicalizer =
            new PushEvaluatorQualityCanonicalizer(new ObjectMapper());
        String composed = "é";
        String decomposed = "e\u0301";

        String first = canonicalizer.sha256(Map.of(
            "text", composed,
            "value", 1.0,
            "nested", Map.of("b", 2, "a", 1)
        ));
        String second = canonicalizer.sha256(Map.of(
            "nested", Map.of("a", 1.00, "b", 2.0),
            "value", 1,
            "text", decomposed
        ));

        assertThat(first).isEqualTo(second);
        assertThat(first).matches("[0-9a-f]{64}");
    }

    private static PairedCorrectness pair(
        String key,
        boolean baseline,
        boolean candidate
    ) {
        return new PairedCorrectness(key, baseline, candidate);
    }

    private static PairedBinaryObservation binaryPair(
        String key,
        boolean oraclePositive,
        PredictedClass baseline,
        PredictedClass candidate,
        String cluster
    ) {
        return new PairedBinaryObservation(
            key, oraclePositive, baseline, candidate,
            1.0, "ALL", cluster
        );
    }
}
