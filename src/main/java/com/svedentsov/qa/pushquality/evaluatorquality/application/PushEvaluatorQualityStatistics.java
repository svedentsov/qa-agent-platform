package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricStatus;
import org.apache.commons.math3.distribution.NormalDistribution;
import org.apache.commons.math3.stat.inference.AlternativeHypothesis;
import org.apache.commons.math3.stat.inference.BinomialTest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Deterministic statistical primitives used by comparison projection.
 * Display rounding is deliberately absent from this layer.
 */
public final class PushEvaluatorQualityStatistics {

    private static final NormalDistribution STANDARD_NORMAL =
        new NormalDistribution(0, 1);
    private static final double UNDEFINED_BOOTSTRAP_LIMIT = 0.01;
    private static final String WEIGHTED_VARIANCE_METHOD =
        "STRATIFIED_PSU_PERCENTILE_BOOTSTRAP_V2";
    private static final List<MetricCode> BASE_BINARY_RATIO_METRICS = List.of(
        MetricCode.ACCURACY,
        MetricCode.PRECISION,
        MetricCode.RECALL,
        MetricCode.SPECIFICITY,
        MetricCode.FALSE_POSITIVE_RATE,
        MetricCode.FALSE_NEGATIVE_RATE,
        MetricCode.FALSE_DISCOVERY_RATE,
        MetricCode.COVERAGE,
        MetricCode.DECISION_COVERAGE,
        MetricCode.ABSTAIN_RATE,
        MetricCode.ERROR_RATE,
        MetricCode.MISSING_RATE,
        MetricCode.F1
    );

    public enum PredictedClass { POSITIVE, NEGATIVE, ABSTAIN, MISSING, ERROR }

    public record BinaryObservation(
        String itemKey,
        boolean oraclePositive,
        PredictedClass prediction,
        double weight,
        String stratum,
        String clusterId
    ) {
        public BinaryObservation {
            if (itemKey == null || itemKey.isBlank()) {
                throw new IllegalArgumentException("itemKey must not be blank");
            }
            Objects.requireNonNull(prediction, "prediction");
            if (!Double.isFinite(weight) || weight <= 0) {
                throw new IllegalArgumentException("weight must be positive");
            }
            stratum = stratum == null || stratum.isBlank() ? "ALL" : stratum;
            clusterId = clusterId == null || clusterId.isBlank()
                ? itemKey : clusterId;
        }

        public BinaryObservation(
            String itemKey,
            boolean oraclePositive,
            PredictedClass prediction
        ) {
            this(itemKey, oraclePositive, prediction, 1.0, "ALL", itemKey);
        }
    }

    public record ConfusionMatrix(
        int truePositive,
        int falsePositive,
        int trueNegative,
        int falseNegative,
        int abstained,
        int missing,
        int errors,
        int eligible,
        int oraclePositive,
        int oracleNegative
    ) {
        public int evaluated() {
            return truePositive + falsePositive + trueNegative
                + falseNegative + abstained;
        }

        public int decided() {
            return truePositive + falsePositive + trueNegative + falseNegative;
        }

        public int correct() {
            return truePositive + trueNegative;
        }

    }

    public record PairedCorrectness(
        String itemKey,
        boolean baselineCorrect,
        boolean candidateCorrect,
        double weight,
        String stratum,
        String clusterId
    ) {
        public PairedCorrectness {
            if (itemKey == null || itemKey.isBlank()) {
                throw new IllegalArgumentException("itemKey must not be blank");
            }
            if (!Double.isFinite(weight) || weight <= 0) {
                throw new IllegalArgumentException("weight must be positive");
            }
            stratum = stratum == null || stratum.isBlank() ? "ALL" : stratum;
            clusterId = clusterId == null || clusterId.isBlank()
                ? itemKey : clusterId;
        }

        public PairedCorrectness(
            String itemKey,
            boolean baselineCorrect,
            boolean candidateCorrect
        ) {
            this(itemKey, baselineCorrect, candidateCorrect, 1.0, "ALL", itemKey);
        }
    }

    public record PairedBinaryObservation(
        String itemKey,
        boolean oraclePositive,
        PredictedClass baselinePrediction,
        PredictedClass candidatePrediction,
        double weight,
        String stratum,
        String clusterId
    ) {
        public PairedBinaryObservation {
            if (itemKey == null || itemKey.isBlank()) {
                throw new IllegalArgumentException("itemKey must not be blank");
            }
            Objects.requireNonNull(baselinePrediction, "baselinePrediction");
            Objects.requireNonNull(candidatePrediction, "candidatePrediction");
            if (!Double.isFinite(weight) || weight <= 0) {
                throw new IllegalArgumentException("weight must be positive");
            }
            stratum = stratum == null || stratum.isBlank() ? "ALL" : stratum;
            clusterId = clusterId == null || clusterId.isBlank()
                ? itemKey : clusterId;
        }
    }

    public record PairedTestResult(
        int baselineOnlyCorrect,
        int candidateOnlyCorrect,
        double pValue,
        String method
    ) {
    }

    public record BootstrapDifference(
        MetricStatus status,
        Double pointEstimate,
        ConfidenceInterval confidenceInterval,
        int replications,
        int undefinedReplications,
        long seed,
        String rngAlgorithm,
        String reasonCode
    ) {
    }

    public record WeightedEstimate(
        MetricStatus status,
        Double value,
        double totalWeight,
        double effectiveSampleSize,
        String reasonCode
    ) {
    }

    public record ReliabilityEstimate(
        MetricStatus status,
        Double alpha,
        ConfidenceInterval confidenceInterval,
        int unitCount,
        int undefinedReplications,
        String reasonCode
    ) {
    }

    public record SampleSizeTarget(
        int target,
        int observed,
        int remaining,
        double alpha,
        double power,
        double minimumDetectableDelta,
        double designEffect,
        String method
    ) {
    }

    /**
     * Frozen aggregate pilot cell. It deliberately contains no source text or
     * row identifier, only the joint distribution needed for reproducible
     * paired power simulation.
     */
    public record PilotJointCell(
        String stratum,
        boolean oraclePositive,
        PredictedClass baselinePrediction,
        PredictedClass candidatePrediction,
        int count
    ) {
        public PilotJointCell {
            stratum = stratum == null || stratum.isBlank()
                ? "ALL" : stratum.trim();
            if (!stratum.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}")) {
                throw new IllegalArgumentException(
                    "pilot stratum must be a bounded code"
                );
            }
            Objects.requireNonNull(
                candidatePrediction, "candidatePrediction"
            );
            if (count <= 0) {
                throw new IllegalArgumentException("pilot cell count must be positive");
            }
        }

        public PilotJointCell(
            boolean oraclePositive,
            PredictedClass baselinePrediction,
            PredictedClass candidatePrediction,
            int count
        ) {
            this(
                "ALL", oraclePositive, baselinePrediction,
                candidatePrediction, count
            );
        }
    }

    public ConfusionMatrix confusionMatrix(List<BinaryObservation> observations) {
        Objects.requireNonNull(observations, "observations");
        int tp = 0;
        int fp = 0;
        int tn = 0;
        int fn = 0;
        int abstained = 0;
        int missing = 0;
        int errors = 0;
        int oraclePositive = 0;
        int oracleNegative = 0;
        Set<String> keys = new LinkedHashSet<>();
        for (BinaryObservation observation : observations) {
            if (!keys.add(observation.itemKey())) {
                throw new IllegalArgumentException(
                    "duplicate itemKey: " + observation.itemKey()
                );
            }
            switch (observation.prediction()) {
                case POSITIVE -> {
                    if (observation.oraclePositive()) oraclePositive++;
                    else oracleNegative++;
                    if (observation.oraclePositive()) tp++;
                    else fp++;
                }
                case NEGATIVE -> {
                    if (observation.oraclePositive()) oraclePositive++;
                    else oracleNegative++;
                    if (observation.oraclePositive()) fn++;
                    else tn++;
                }
                case ABSTAIN -> {
                    if (observation.oraclePositive()) oraclePositive++;
                    else oracleNegative++;
                    abstained++;
                }
                case MISSING -> missing++;
                case ERROR -> errors++;
            }
        }
        return new ConfusionMatrix(
            tp, fp, tn, fn, abstained, missing, errors, observations.size(),
            oraclePositive, oracleNegative
        );
    }

    public Map<MetricCode, MetricEstimateV2> binaryMetrics(
        ConfusionMatrix matrix,
        double confidenceLevel
    ) {
        return binaryMetrics(matrix, confidenceLevel, 1.0);
    }

    public Map<MetricCode, MetricEstimateV2> binaryMetrics(
        ConfusionMatrix matrix,
        double confidenceLevel,
        double fBeta
    ) {
        Objects.requireNonNull(matrix, "matrix");
        requireBeta(fBeta);
        Map<MetricCode, MetricEstimateV2> result = new LinkedHashMap<>();
        result.put(MetricCode.ACCURACY, proportion(
            MetricCode.ACCURACY, MetricDirection.HIGHER_IS_BETTER,
            matrix.correct(), matrix.evaluated(), confidenceLevel
        ));
        result.put(MetricCode.PRECISION, proportion(
            MetricCode.PRECISION, MetricDirection.HIGHER_IS_BETTER,
            matrix.truePositive(), matrix.truePositive() + matrix.falsePositive(),
            confidenceLevel
        ));
        result.put(MetricCode.RECALL, proportion(
            MetricCode.RECALL, MetricDirection.HIGHER_IS_BETTER,
            matrix.truePositive(), matrix.oraclePositive(),
            confidenceLevel
        ));
        result.put(MetricCode.SPECIFICITY, proportion(
            MetricCode.SPECIFICITY, MetricDirection.HIGHER_IS_BETTER,
            matrix.trueNegative(), matrix.oracleNegative(),
            confidenceLevel
        ));
        result.put(MetricCode.FALSE_POSITIVE_RATE, proportion(
            MetricCode.FALSE_POSITIVE_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.falsePositive(), matrix.oracleNegative(),
            confidenceLevel
        ));
        result.put(MetricCode.FALSE_NEGATIVE_RATE, proportion(
            MetricCode.FALSE_NEGATIVE_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.oraclePositive() - matrix.truePositive(),
            matrix.oraclePositive(),
            confidenceLevel
        ));
        result.put(MetricCode.FALSE_DISCOVERY_RATE, proportion(
            MetricCode.FALSE_DISCOVERY_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.falsePositive(), matrix.truePositive() + matrix.falsePositive(),
            confidenceLevel
        ));
        result.put(MetricCode.COVERAGE, proportion(
            MetricCode.COVERAGE, MetricDirection.HIGHER_IS_BETTER,
            matrix.evaluated(), matrix.eligible(), confidenceLevel
        ));
        result.put(MetricCode.DECISION_COVERAGE, proportion(
            MetricCode.DECISION_COVERAGE, MetricDirection.HIGHER_IS_BETTER,
            matrix.decided(), matrix.eligible(), confidenceLevel
        ));
        result.put(MetricCode.ABSTAIN_RATE, proportion(
            MetricCode.ABSTAIN_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.abstained(), matrix.eligible(), confidenceLevel
        ));
        result.put(MetricCode.ERROR_RATE, proportion(
            MetricCode.ERROR_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.errors(), matrix.eligible(), confidenceLevel
        ));
        result.put(MetricCode.MISSING_RATE, proportion(
            MetricCode.MISSING_RATE, MetricDirection.LOWER_IS_BETTER,
            matrix.missing(), matrix.eligible(), confidenceLevel
        ));
        result.put(MetricCode.F1, fScore(matrix, 1.0, confidenceLevel));
        if (Double.compare(fBeta, 1.0) != 0) {
            result.put(
                MetricCode.F_BETA,
                fScore(matrix, fBeta, confidenceLevel)
            );
        }
        return Map.copyOf(result);
    }

    /**
     * Unweighted binary estimates for a held-out golden sample. Nonlinear
     * F-scores receive a deterministic stratified PSU bootstrap interval so
     * they can participate in the same sufficiency gate as Wilson-backed
     * proportion metrics. The method rejects non-unit weights instead of
     * silently discarding a sampling design.
     */
    public Map<MetricCode, MetricEstimateV2> unweightedBinaryMetrics(
        List<BinaryObservation> observations,
        double confidenceLevel,
        int replications,
        long seed,
        double fBeta
    ) {
        Objects.requireNonNull(observations, "observations");
        requireBeta(fBeta);
        if (replications < 100) {
            throw new IllegalArgumentException("replications must be at least 100");
        }
        if (observations.stream().anyMatch(observation ->
            Double.compare(observation.weight(), 1.0) != 0)) {
            throw new IllegalArgumentException(
                "unweighted metrics require unit observation weights"
            );
        }

        ConfusionMatrix matrix = confusionMatrix(observations);
        Map<MetricCode, MetricEstimateV2> result = new LinkedHashMap<>(
            binaryMetrics(matrix, confidenceLevel, fBeta)
        );
        List<MetricCode> fScores = Double.compare(fBeta, 1.0) == 0
            ? List.of(MetricCode.F1)
            : List.of(MetricCode.F1, MetricCode.F_BETA);
        if (observations.isEmpty()) {
            return Map.copyOf(result);
        }

        Map<String, List<List<BinaryObservation>>> strata =
            clustersByStratum(observations);
        Map<MetricCode, double[]> values = new LinkedHashMap<>();
        Map<MetricCode, Integer> undefined = new LinkedHashMap<>();
        fScores.forEach(metric -> {
            values.put(metric, new double[replications]);
            undefined.put(metric, 0);
        });

        SplittableRandom random = new SplittableRandom(seed);
        for (int iteration = 0; iteration < replications; iteration++) {
            WeightedCells sampled = new WeightedCells();
            for (List<List<BinaryObservation>> clusters : strata.values()) {
                for (int index = 0; index < clusters.size(); index++) {
                    for (BinaryObservation observation
                        : clusters.get(random.nextInt(clusters.size()))) {
                        sampled.add(
                            observation.oraclePositive(),
                            observation.prediction(),
                            1.0
                        );
                    }
                }
            }
            for (MetricCode metric : fScores) {
                Ratio ratio = ratio(metric, sampled, fBeta);
                if (ratio.denominator == 0) {
                    values.get(metric)[iteration] = Double.NaN;
                    undefined.compute(metric, (ignored, count) -> count + 1);
                } else {
                    values.get(metric)[iteration] = ratio.numerator
                        / ratio.denominator;
                }
            }
        }

        double tail = (1 - confidenceLevel) / 2;
        for (MetricCode metric : fScores) {
            MetricEstimateV2 point = result.get(metric);
            if (point == null || point.status() != MetricStatus.DEFINED) {
                continue;
            }
            int undefinedCount = undefined.get(metric);
            if ((double) undefinedCount / replications
                > UNDEFINED_BOOTSTRAP_LIMIT) {
                result.put(metric, unweightedBootstrapUnavailable(
                    point, confidenceLevel,
                    "TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS"
                ));
                continue;
            }
            double[] defined = java.util.Arrays.stream(values.get(metric))
                .filter(Double::isFinite)
                .sorted()
                .toArray();
            if (defined.length == 0) {
                result.put(metric, unweightedBootstrapUnavailable(
                    point, confidenceLevel,
                    "NO_DEFINED_BOOTSTRAP_REPLICATIONS"
                ));
                continue;
            }
            ConfidenceInterval interval = new ConfidenceInterval(
                percentile(defined, tail),
                percentile(defined, 1 - tail),
                "UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
            );
            result.put(metric, new MetricEstimateV2(
                metric,
                point.direction(),
                MetricStatus.DEFINED,
                point.value(),
                point.numerator(),
                point.denominator(),
                point.sampleSize(),
                null,
                confidenceLevel,
                interval,
                false,
                null,
                "UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP_V1",
                null,
                null
            ));
        }
        return Map.copyOf(result);
    }

    /**
     * Hájek inverse-probability estimates with a deterministic stratified PSU
     * bootstrap. A cluster is always resampled as one unit, so paired campaign
     * or batch members cannot be split by the variance estimator.
     */
    public Map<MetricCode, MetricEstimateV2> weightedBinaryMetrics(
        List<BinaryObservation> observations,
        double confidenceLevel,
        int replications,
        long seed,
        String samplingDesignDigest
    ) {
        return weightedBinaryMetrics(
            observations, confidenceLevel, replications, seed,
            samplingDesignDigest, 1.0
        );
    }

    public Map<MetricCode, MetricEstimateV2> weightedBinaryMetrics(
        List<BinaryObservation> observations,
        double confidenceLevel,
        int replications,
        long seed,
        String samplingDesignDigest,
        double fBeta
    ) {
        Objects.requireNonNull(observations, "observations");
        requireBeta(fBeta);
        if (replications < 100) {
            throw new IllegalArgumentException("replications must be at least 100");
        }
        if (samplingDesignDigest == null
            || !samplingDesignDigest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("samplingDesignDigest must be sha256");
        }
        Set<String> keys = new LinkedHashSet<>();
        observations.forEach(observation -> {
            if (!keys.add(observation.itemKey())) {
                throw new IllegalArgumentException(
                    "duplicate itemKey: " + observation.itemKey()
                );
            }
        });

        WeightedCells point = weightedCells(observations);
        Map<String, List<List<BinaryObservation>>> strata = clustersByStratum(
            observations
        );
        double effectiveSampleSize = stratifiedPsuEffectiveSampleSize(strata);
        List<BinaryObservation> qualityObservations = observations.stream()
            .filter(observation -> qualityResultAvailable(
                observation.prediction()
            ))
            .toList();
        double qualityEffectiveSampleSize = stratifiedPsuEffectiveSampleSize(
            clustersByStratum(qualityObservations)
        );
        Map<MetricCode, double[]> values = new LinkedHashMap<>();
        Map<MetricCode, Integer> undefined = new LinkedHashMap<>();
        List<MetricCode> binaryRatioMetrics = binaryRatioMetrics(fBeta);
        binaryRatioMetrics.forEach(metric -> {
            values.put(metric, new double[replications]);
            undefined.put(metric, 0);
        });

        SplittableRandom random = new SplittableRandom(seed);
        for (int iteration = 0; iteration < replications; iteration++) {
            WeightedCells sampled = new WeightedCells();
            for (List<List<BinaryObservation>> clusters : strata.values()) {
                for (int index = 0; index < clusters.size(); index++) {
                    clusters.get(random.nextInt(clusters.size()))
                        .forEach(sampled::add);
                }
            }
            for (MetricCode metric : binaryRatioMetrics) {
                Ratio ratio = ratio(metric, sampled, fBeta);
                if (ratio.denominator == 0) {
                    values.get(metric)[iteration] = Double.NaN;
                    undefined.compute(metric, (ignored, count) -> count + 1);
                } else {
                    values.get(metric)[iteration] = ratio.numerator
                        / ratio.denominator;
                }
            }
        }

        Map<MetricCode, MetricEstimateV2> result = new LinkedHashMap<>();
        double tail = (1 - confidenceLevel) / 2;
        for (MetricCode metric : binaryRatioMetrics) {
            Ratio pointRatio = ratio(metric, point, fBeta);
            MetricDirection direction = direction(metric);
            boolean fullPopulation = usesFullTechnicalPopulation(metric);
            int sampleSize = fullPopulation
                ? observations.size() : qualityObservations.size();
            double metricEffectiveSampleSize = fullPopulation
                ? effectiveSampleSize : qualityEffectiveSampleSize;
            if (pointRatio.denominator == 0) {
                result.put(metric, weightedUnavailable(
                    metric, direction, MetricStatus.UNDEFINED,
                    pointRatio.numerator, pointRatio.denominator,
                    sampleSize, metricEffectiveSampleSize, confidenceLevel,
                    samplingDesignDigest, "ZERO_DENOMINATOR"
                ));
                continue;
            }
            int undefinedCount = undefined.get(metric);
            if ((double) undefinedCount / replications
                > UNDEFINED_BOOTSTRAP_LIMIT) {
                result.put(metric, weightedUnavailable(
                    metric, direction, MetricStatus.INSUFFICIENT_EVIDENCE,
                    pointRatio.numerator, pointRatio.denominator,
                    sampleSize, metricEffectiveSampleSize, confidenceLevel,
                    samplingDesignDigest,
                    "TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS"
                ));
                continue;
            }
            double[] defined = java.util.Arrays.stream(values.get(metric))
                .filter(Double::isFinite)
                .sorted()
                .toArray();
            if (defined.length == 0) {
                result.put(metric, weightedUnavailable(
                    metric, direction, MetricStatus.INSUFFICIENT_EVIDENCE,
                    pointRatio.numerator, pointRatio.denominator,
                    sampleSize, metricEffectiveSampleSize, confidenceLevel,
                    samplingDesignDigest,
                    "NO_DEFINED_BOOTSTRAP_REPLICATIONS"
                ));
                continue;
            }
            result.put(metric, new MetricEstimateV2(
                metric,
                direction,
                MetricStatus.DEFINED,
                pointRatio.numerator / pointRatio.denominator,
                pointRatio.numerator,
                pointRatio.denominator,
                sampleSize,
                metricEffectiveSampleSize,
                confidenceLevel,
                new ConfidenceInterval(
                    percentile(defined, tail),
                    percentile(defined, 1 - tail),
                    "STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
                ),
                true,
                "INVERSE_PROBABILITY_HAJEK",
                WEIGHTED_VARIANCE_METHOD,
                samplingDesignDigest,
                null
            ));
        }
        return Map.copyOf(result);
    }

    public MetricEstimateV2 proportion(
        MetricCode metric,
        MetricDirection direction,
        double numerator,
        double denominator,
        double confidenceLevel
    ) {
        if (denominator == 0.0) {
            return MetricEstimateV2.undefined(
                metric, direction, numerator, denominator, 0,
                confidenceLevel, "ZERO_DENOMINATOR"
            );
        }
        if (numerator < 0 || denominator < 0 || numerator > denominator) {
            throw new IllegalArgumentException("invalid proportion counts");
        }
        double value = numerator / denominator;
        ConfidenceInterval interval = wilsonInterval(
            numerator, denominator, confidenceLevel
        );
        return MetricEstimateV2.defined(
            metric, direction, value, numerator, denominator,
            (int) Math.round(denominator), confidenceLevel, interval
        );
    }

    public MetricEstimateV2 fScore(
        ConfusionMatrix matrix,
        double beta,
        double confidenceLevel
    ) {
        if (!Double.isFinite(beta) || beta <= 0) {
            throw new IllegalArgumentException("beta must be positive");
        }
        double betaSquared = beta * beta;
        double numerator = (1 + betaSquared) * matrix.truePositive();
        double denominator = numerator
            + betaSquared * (matrix.oraclePositive() - matrix.truePositive())
            + matrix.falsePositive();
        MetricCode metric = beta == 1.0 ? MetricCode.F1 : MetricCode.F_BETA;
        if (denominator == 0) {
            return MetricEstimateV2.undefined(
                metric, MetricDirection.HIGHER_IS_BETTER,
                numerator, denominator, matrix.evaluated(), confidenceLevel,
                "ZERO_POSITIVE_PREDICTIONS_AND_ORACLE"
            );
        }
        double value = numerator / denominator;
        return MetricEstimateV2.defined(
            metric, MetricDirection.HIGHER_IS_BETTER, value, numerator,
            denominator, matrix.evaluated(), confidenceLevel,
            ConfidenceInterval.unavailable("PAIRED_BOOTSTRAP_REQUIRED")
        );
    }

    public ConfidenceInterval wilsonInterval(
        double successes,
        double trials,
        double confidenceLevel
    ) {
        if (trials <= 0 || successes < 0 || successes > trials) {
            return ConfidenceInterval.unavailable("WILSON_SCORE");
        }
        double z = criticalValue(confidenceLevel);
        double p = successes / trials;
        double zSquared = z * z;
        double denominator = 1 + zSquared / trials;
        double center = (p + zSquared / (2 * trials)) / denominator;
        double halfWidth = z * Math.sqrt(
            (p * (1 - p) / trials) + zSquared / (4 * trials * trials)
        ) / denominator;
        return new ConfidenceInterval(
            Math.max(0, center - halfWidth),
            Math.min(1, center + halfWidth),
            "WILSON_SCORE"
        );
    }

    public PairedTestResult mcnemarExact(List<PairedCorrectness> pairs) {
        Objects.requireNonNull(pairs, "pairs");
        int baselineOnly = 0;
        int candidateOnly = 0;
        Set<String> keys = new LinkedHashSet<>();
        for (PairedCorrectness pair : pairs) {
            if (!keys.add(pair.itemKey())) {
                throw new IllegalArgumentException(
                    "duplicate paired itemKey: " + pair.itemKey()
                );
            }
            if (pair.baselineCorrect() && !pair.candidateCorrect()) {
                baselineOnly++;
            } else if (!pair.baselineCorrect() && pair.candidateCorrect()) {
                candidateOnly++;
            }
        }
        int discordant = baselineOnly + candidateOnly;
        double pValue = discordant == 0 ? 1.0 : new BinomialTest().binomialTest(
            discordant,
            Math.min(baselineOnly, candidateOnly),
            0.5,
            AlternativeHypothesis.TWO_SIDED
        );
        return new PairedTestResult(
            baselineOnly, candidateOnly, pValue, "MCNEMAR_EXACT_BINOMIAL"
        );
    }

    public BootstrapDifference pairedAccuracyBootstrap(
        List<PairedCorrectness> pairs,
        int replications,
        double confidenceLevel,
        long seed
    ) {
        Objects.requireNonNull(pairs, "pairs");
        if (pairs.isEmpty()) {
            return insufficientBootstrap(
                replications, replications, seed, "EMPTY_PAIRED_SAMPLE"
            );
        }
        if (replications < 100) {
            throw new IllegalArgumentException("replications must be at least 100");
        }
        double point = accuracyDifference(pairs);
        Map<String, List<List<PairedCorrectness>>> strata =
            pairedClustersByStratum(pairs);
        SplittableRandom random = new SplittableRandom(seed);
        double[] values = new double[replications];
        int undefined = 0;
        for (int iteration = 0; iteration < replications; iteration++) {
            double baselineCorrect = 0;
            double candidateCorrect = 0;
            double totalWeight = 0;
            for (List<List<PairedCorrectness>> clusters : strata.values()) {
                for (int index = 0; index < clusters.size(); index++) {
                    for (PairedCorrectness pair
                        : clusters.get(random.nextInt(clusters.size()))) {
                        totalWeight += pair.weight();
                        if (pair.baselineCorrect()) {
                            baselineCorrect += pair.weight();
                        }
                        if (pair.candidateCorrect()) {
                            candidateCorrect += pair.weight();
                        }
                    }
                }
            }
            if (totalWeight == 0) {
                undefined++;
                values[iteration] = Double.NaN;
            } else {
                values[iteration] = candidateCorrect / totalWeight
                    - baselineCorrect / totalWeight;
            }
        }
        if ((double) undefined / replications > UNDEFINED_BOOTSTRAP_LIMIT) {
            return insufficientBootstrap(
                replications, undefined, seed,
                "TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS"
            );
        }
        double[] defined = java.util.Arrays.stream(values)
            .filter(Double::isFinite)
            .sorted()
            .toArray();
        if (defined.length == 0) {
            return insufficientBootstrap(
                replications, undefined, seed, "NO_DEFINED_BOOTSTRAP_REPLICATIONS"
            );
        }
        double tail = (1 - confidenceLevel) / 2;
        return new BootstrapDifference(
            MetricStatus.DEFINED,
            point,
            new ConfidenceInterval(
                percentile(defined, tail),
                percentile(defined, 1 - tail),
                "STRATIFIED_PSU_PAIRED_PERCENTILE_BOOTSTRAP"
            ),
            replications,
            undefined,
            seed,
            "java.util.SplittableRandom-v1",
            null
        );
    }

    public BootstrapDifference pairedMetricBootstrap(
        List<PairedBinaryObservation> pairs,
        MetricCode metric,
        int replications,
        double confidenceLevel,
        long seed
    ) {
        if (metric == MetricCode.F_BETA) {
            throw new IllegalArgumentException(
                "F_BETA requires an explicit beta parameter"
            );
        }
        return pairedMetricBootstrap(
            pairs, metric, replications, confidenceLevel, seed, 1.0
        );
    }

    public BootstrapDifference pairedMetricBootstrap(
        List<PairedBinaryObservation> pairs,
        MetricCode metric,
        int replications,
        double confidenceLevel,
        long seed,
        double fBeta
    ) {
        Objects.requireNonNull(pairs, "pairs");
        Objects.requireNonNull(metric, "metric");
        requireBeta(fBeta);
        if (!isBinaryRatioMetric(metric)) {
            throw new IllegalArgumentException(
                "metric is not a supported binary ratio: " + metric
            );
        }
        if (metric == MetricCode.F_BETA
            && Double.compare(fBeta, 1.0) == 0) {
            throw new IllegalArgumentException(
                "F_BETA beta must differ from 1; use F1 for beta=1"
            );
        }
        if (pairs.isEmpty()) {
            return insufficientBootstrap(
                replications, replications, seed, "EMPTY_PAIRED_SAMPLE"
            );
        }
        if (replications < 100) {
            throw new IllegalArgumentException("replications must be at least 100");
        }
        Set<String> keys = new LinkedHashSet<>();
        pairs.forEach(pair -> {
            if (!keys.add(pair.itemKey())) {
                throw new IllegalArgumentException(
                    "duplicate paired itemKey: " + pair.itemKey()
                );
            }
        });
        WeightedCells baselinePoint = new WeightedCells();
        WeightedCells candidatePoint = new WeightedCells();
        pairs.forEach(pair -> addPair(
            baselinePoint, candidatePoint, pair
        ));
        Ratio baselineRatio = ratio(metric, baselinePoint, fBeta);
        Ratio candidateRatio = ratio(metric, candidatePoint, fBeta);
        if (baselineRatio.denominator == 0
            || candidateRatio.denominator == 0) {
            return insufficientBootstrap(
                replications, replications, seed,
                "ZERO_DENOMINATOR_IN_PAIRED_EFFECT"
            );
        }
        double point = candidateRatio.numerator / candidateRatio.denominator
            - baselineRatio.numerator / baselineRatio.denominator;
        Map<String, List<List<PairedBinaryObservation>>> strata =
            pairedBinaryClustersByStratum(pairs);
        SplittableRandom random = new SplittableRandom(seed);
        double[] values = new double[replications];
        int undefined = 0;
        for (int iteration = 0; iteration < replications; iteration++) {
            WeightedCells baseline = new WeightedCells();
            WeightedCells candidate = new WeightedCells();
            for (List<List<PairedBinaryObservation>> clusters : strata.values()) {
                for (int index = 0; index < clusters.size(); index++) {
                    for (PairedBinaryObservation pair
                        : clusters.get(random.nextInt(clusters.size()))) {
                        addPair(baseline, candidate, pair);
                    }
                }
            }
            Ratio baselineSample = ratio(metric, baseline, fBeta);
            Ratio candidateSample = ratio(metric, candidate, fBeta);
            if (baselineSample.denominator == 0
                || candidateSample.denominator == 0) {
                values[iteration] = Double.NaN;
                undefined++;
            } else {
                values[iteration] = candidateSample.numerator
                    / candidateSample.denominator
                    - baselineSample.numerator / baselineSample.denominator;
            }
        }
        if ((double) undefined / replications > UNDEFINED_BOOTSTRAP_LIMIT) {
            return insufficientBootstrap(
                replications, undefined, seed,
                "TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS"
            );
        }
        double[] defined = java.util.Arrays.stream(values)
            .filter(Double::isFinite)
            .sorted()
            .toArray();
        if (defined.length == 0) {
            return insufficientBootstrap(
                replications, undefined, seed,
                "NO_DEFINED_BOOTSTRAP_REPLICATIONS"
            );
        }
        double tail = (1 - confidenceLevel) / 2;
        return new BootstrapDifference(
            MetricStatus.DEFINED,
            point,
            new ConfidenceInterval(
                percentile(defined, tail),
                percentile(defined, 1 - tail),
                "STRATIFIED_PSU_PAIRED_PERCENTILE_BOOTSTRAP"
            ),
            replications,
            undefined,
            seed,
            "java.util.SplittableRandom-v1",
            null
        );
    }

    public WeightedEstimate weightedMean(
        List<Double> values,
        List<Double> weights
    ) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(weights, "weights");
        if (values.size() != weights.size()) {
            throw new IllegalArgumentException("values and weights must align");
        }
        if (values.isEmpty()) {
            return new WeightedEstimate(
                MetricStatus.UNAVAILABLE, null, 0, 0, "EMPTY_WEIGHTED_SAMPLE"
            );
        }
        double weightedTotal = 0;
        double totalWeight = 0;
        double squaredWeight = 0;
        for (int index = 0; index < values.size(); index++) {
            Double value = values.get(index);
            Double weight = weights.get(index);
            if (value == null || weight == null || !Double.isFinite(value)
                || !Double.isFinite(weight) || weight <= 0) {
                return new WeightedEstimate(
                    MetricStatus.INSUFFICIENT_EVIDENCE,
                    null,
                    totalWeight,
                    0,
                    "INVALID_OR_MISSING_INCLUSION_WEIGHT"
                );
            }
            weightedTotal += value * weight;
            totalWeight += weight;
            squaredWeight += weight * weight;
        }
        double effective = totalWeight * totalWeight / squaredWeight;
        return new WeightedEstimate(
            MetricStatus.DEFINED,
            weightedTotal / totalWeight,
            totalWeight,
            effective,
            null
        );
    }

    public ReliabilityEstimate krippendorffNominal(
        List<List<String>> unitRatings,
        int bootstrapReplications,
        double confidenceLevel,
        long seed
    ) {
        Objects.requireNonNull(unitRatings, "unitRatings");
        List<List<String>> complete = unitRatings.stream()
            .map(List::copyOf)
            .filter(ratings -> ratings.size() >= 2)
            .toList();
        if (complete.size() < 2) {
            return new ReliabilityEstimate(
                MetricStatus.INSUFFICIENT_EVIDENCE,
                null,
                ConfidenceInterval.unavailable("PAIRED_UNIT_BOOTSTRAP"),
                complete.size(),
                bootstrapReplications,
                "TOO_FEW_DOUBLE_RATED_UNITS"
            );
        }
        Double alpha = nominalAlpha(complete);
        if (alpha == null) {
            return new ReliabilityEstimate(
                MetricStatus.UNDEFINED,
                null,
                ConfidenceInterval.unavailable("PAIRED_UNIT_BOOTSTRAP"),
                complete.size(),
                bootstrapReplications,
                "NO_EXPECTED_DISAGREEMENT"
            );
        }
        if (bootstrapReplications < 100) {
            throw new IllegalArgumentException(
                "bootstrapReplications must be at least 100"
            );
        }
        SplittableRandom random = new SplittableRandom(seed);
        List<Double> estimates = new ArrayList<>(bootstrapReplications);
        int undefined = 0;
        for (int iteration = 0; iteration < bootstrapReplications; iteration++) {
            List<List<String>> sample = new ArrayList<>(complete.size());
            for (int index = 0; index < complete.size(); index++) {
                sample.add(complete.get(random.nextInt(complete.size())));
            }
            Double estimate = nominalAlpha(sample);
            if (estimate == null) undefined++;
            else estimates.add(estimate);
        }
        if ((double) undefined / bootstrapReplications > UNDEFINED_BOOTSTRAP_LIMIT) {
            return new ReliabilityEstimate(
                MetricStatus.INSUFFICIENT_EVIDENCE,
                null,
                ConfidenceInterval.unavailable("PAIRED_UNIT_BOOTSTRAP"),
                complete.size(),
                undefined,
                "TOO_MANY_UNDEFINED_BOOTSTRAP_REPLICATIONS"
            );
        }
        estimates.sort(Double::compareTo);
        double tail = (1 - confidenceLevel) / 2;
        double[] sorted = estimates.stream().mapToDouble(Double::doubleValue).toArray();
        return new ReliabilityEstimate(
            MetricStatus.DEFINED,
            alpha,
            new ConfidenceInterval(
                percentile(sorted, tail),
                percentile(sorted, 1 - tail),
                "PAIRED_UNIT_BOOTSTRAP"
            ),
            complete.size(),
            undefined,
            null
        );
    }

    public SampleSizeTarget pairedSampleSizeTarget(
        int observed,
        double baselineRate,
        double discordantRate,
        double minimumDetectableDelta,
        double alpha,
        double power,
        double designEffect,
        double expectedUsableFraction
    ) {
        requireProbability(baselineRate, "baselineRate");
        requireProbability(discordantRate, "discordantRate");
        if (!(minimumDetectableDelta > 0 && minimumDetectableDelta < 1)) {
            throw new IllegalArgumentException(
                "minimumDetectableDelta must be in (0,1)"
            );
        }
        if (!(alpha > 0 && alpha < 1) || !(power > 0 && power < 1)) {
            throw new IllegalArgumentException("alpha and power must be in (0,1)");
        }
        if (designEffect < 1 || expectedUsableFraction <= 0
            || expectedUsableFraction > 1) {
            throw new IllegalArgumentException("invalid sampling adjustment");
        }
        double q = Math.max(
            discordantRate,
            minimumDetectableDelta + 1e-9
        );
        double zAlpha = STANDARD_NORMAL.inverseCumulativeProbability(1 - alpha / 2);
        double zPower = STANDARD_NORMAL.inverseCumulativeProbability(power);
        double raw = Math.pow(
            zAlpha * Math.sqrt(q)
                + zPower * Math.sqrt(Math.max(q - minimumDetectableDelta
                    * minimumDetectableDelta, 1e-12)),
            2
        ) / (minimumDetectableDelta * minimumDetectableDelta);
        // baselineRate is part of the frozen pilot snapshot even when the paired
        // discordance formula is authoritative; validating it prevents a hidden
        // magic prevalence assumption.
        double prevalenceStability = Math.max(
            1.0,
            4 * baselineRate * (1 - baselineRate)
        );
        int target = (int) Math.ceil(
            raw * designEffect * prevalenceStability / expectedUsableFraction
        );
        return new SampleSizeTarget(
            target,
            observed,
            Math.max(0, target - observed),
            alpha,
            power,
            minimumDetectableDelta,
            designEffect,
            "PAIRED_MCNEMAR_NORMAL_APPROXIMATION_WITH_DESIGN_EFFECT"
        );
    }

    /**
     * Deterministic Monte-Carlo power target for nonlinear paired ratios.
     * The simulation estimates the sampling variance from the complete frozen
     * truth × baseline prediction × candidate prediction pilot distribution;
     * a normal non-central approximation then evaluates two-sided power at the
     * policy MDE. This is intentionally used for precision/F1/F-beta, where a
     * McNemar correctness shortcut would be statistically invalid.
     */
    public SampleSizeTarget monteCarloPairedMetricSampleSizeTarget(
        int observed,
        MetricCode metric,
        List<PilotJointCell> pilotCells,
        double minimumDetectableDelta,
        double alpha,
        double power,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long seed,
        double fBeta
    ) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(pilotCells, "pilotCells");
        if (!Set.of(
            MetricCode.PRECISION,
            MetricCode.FALSE_DISCOVERY_RATE,
            MetricCode.F1,
            MetricCode.F_BETA
        ).contains(metric)) {
            throw new IllegalArgumentException(
                "Monte Carlo paired target is only defined for precision/FDR/F1/F-beta"
            );
        }
        if (metric == MetricCode.F_BETA) requireBeta(fBeta);
        if (pilotCells.isEmpty()) {
            throw new IllegalArgumentException("pilotCells must not be empty");
        }
        if (pilotCells.stream().anyMatch(cell ->
            cell.baselinePrediction() == null)) {
            throw new IllegalArgumentException(
                "paired pilot cells require baseline predictions"
            );
        }
        if (!(minimumDetectableDelta > 0 && minimumDetectableDelta < 1)) {
            throw new IllegalArgumentException(
                "minimumDetectableDelta must be in (0,1)"
            );
        }
        if (!(alpha > 0 && alpha < 1) || !(power > 0 && power < 1)) {
            throw new IllegalArgumentException("alpha and power must be in (0,1)");
        }
        if (designEffect < 1 || expectedUsableFraction <= 0
            || expectedUsableFraction > 1) {
            throw new IllegalArgumentException("invalid sampling adjustment");
        }
        if (simulationReplications < 1_000
            || simulationReplications > 100_000) {
            throw new IllegalArgumentException(
                "simulationReplications must be in [1000,100000]"
            );
        }
        long pilotCount = pilotCells.stream().mapToLong(PilotJointCell::count).sum();
        if (pilotCount < 20) {
            throw new IllegalArgumentException(
                "at least 20 pilot observations are required"
            );
        }
        double[] cumulative = new double[pilotCells.size()];
        double running = 0;
        for (int index = 0; index < pilotCells.size(); index++) {
            running += (double) pilotCells.get(index).count() / pilotCount;
            cumulative[index] = running;
        }
        cumulative[cumulative.length - 1] = 1.0;

        int low = 15;
        int high = 32;
        while (high < 20_000 && monteCarloPower(
            metric, pilotCells, cumulative, high, minimumDetectableDelta,
            alpha, simulationReplications, seed, fBeta
        ) < power) {
            low = high;
            high *= 2;
        }
        if (high > 20_000) high = 20_000;
        if (monteCarloPower(
            metric, pilotCells, cumulative, high, minimumDetectableDelta,
            alpha, simulationReplications, seed, fBeta
        ) < power) {
            throw new IllegalArgumentException(
                "pilot distribution cannot reach requested power within 20000 observations"
            );
        }
        while (low + 1 < high) {
            int middle = low + (high - low) / 2;
            if (monteCarloPower(
                metric, pilotCells, cumulative, middle,
                minimumDetectableDelta, alpha, simulationReplications,
                seed, fBeta
            ) >= power) high = middle;
            else low = middle;
        }
        int target = (int) Math.ceil(
            high * designEffect / expectedUsableFraction
        );
        return new SampleSizeTarget(
            target,
            observed,
            Math.max(0, target - observed),
            alpha,
            power,
            minimumDetectableDelta,
            designEffect,
            "PAIRED_JOINT_CELL_MONTE_CARLO_POWER_V1:" + metric
        );
    }

    public Map<String, Double> benjaminiHochberg(Map<String, Double> pValues) {
        Objects.requireNonNull(pValues, "pValues");
        List<Map.Entry<String, Double>> sorted = pValues.entrySet().stream()
            .peek(entry -> requireProbability(entry.getValue(), "pValue"))
            .sorted(Map.Entry.comparingByValue())
            .toList();
        Map<String, Double> adjusted = new LinkedHashMap<>();
        double runningMinimum = 1.0;
        for (int index = sorted.size() - 1; index >= 0; index--) {
            Map.Entry<String, Double> entry = sorted.get(index);
            double candidate = entry.getValue() * sorted.size() / (index + 1.0);
            runningMinimum = Math.min(runningMinimum, candidate);
            adjusted.put(entry.getKey(), Math.min(1.0, runningMinimum));
        }
        Map<String, Double> originalOrder = new LinkedHashMap<>();
        pValues.keySet().forEach(key -> originalOrder.put(key, adjusted.get(key)));
        return Map.copyOf(originalOrder);
    }

    private static double monteCarloPower(
        MetricCode metric,
        List<PilotJointCell> cells,
        double[] cumulative,
        int sampleSize,
        double minimumDetectableDelta,
        double alpha,
        int replications,
        long seed,
        double fBeta
    ) {
        SplittableRandom random = new SplittableRandom(
            seed ^ (0x9E3779B97F4A7C15L * sampleSize) ^ metric.ordinal()
        );
        double sum = 0;
        double sumSquares = 0;
        int defined = 0;
        int undefined = 0;
        for (int replication = 0; replication < replications; replication++) {
            WeightedCells baseline = new WeightedCells();
            WeightedCells candidate = new WeightedCells();
            for (int draw = 0; draw < sampleSize; draw++) {
                PilotJointCell cell = cells.get(
                    cumulativeIndex(cumulative, random.nextDouble())
                );
                baseline.add(
                    cell.oraclePositive(), cell.baselinePrediction(), 1.0
                );
                candidate.add(
                    cell.oraclePositive(), cell.candidatePrediction(), 1.0
                );
            }
            Ratio baselineRatio = ratio(metric, baseline, fBeta);
            Ratio candidateRatio = ratio(metric, candidate, fBeta);
            if (baselineRatio.denominator <= 0
                || candidateRatio.denominator <= 0) {
                undefined++;
                continue;
            }
            double delta = candidateRatio.numerator / candidateRatio.denominator
                - baselineRatio.numerator / baselineRatio.denominator;
            sum += delta;
            sumSquares += delta * delta;
            defined++;
        }
        if ((double) undefined / replications > UNDEFINED_BOOTSTRAP_LIMIT
            || defined < 2) return -1;
        double variance = Math.max(
            0,
            (sumSquares - sum * sum / defined) / (defined - 1)
        );
        double standardError = Math.sqrt(variance);
        if (standardError == 0) return 1.0;
        double zAlpha = STANDARD_NORMAL.inverseCumulativeProbability(1 - alpha / 2);
        double nonCentrality = minimumDetectableDelta / standardError;
        return 1 - STANDARD_NORMAL.cumulativeProbability(
            zAlpha - nonCentrality
        ) + STANDARD_NORMAL.cumulativeProbability(
            -zAlpha - nonCentrality
        );
    }

    private static int cumulativeIndex(double[] cumulative, double value) {
        int low = 0;
        int high = cumulative.length - 1;
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (value <= cumulative[middle]) high = middle;
            else low = middle + 1;
        }
        return low;
    }

    private static Map<String, List<List<BinaryObservation>>> clustersByStratum(
        List<BinaryObservation> observations
    ) {
        Map<String, Map<String, List<BinaryObservation>>> indexed =
            new LinkedHashMap<>();
        for (BinaryObservation observation : observations) {
            indexed.computeIfAbsent(
                    observation.stratum(), ignored -> new LinkedHashMap<>()
                )
                .computeIfAbsent(
                    observation.clusterId(), ignored -> new ArrayList<>()
                )
                .add(observation);
        }
        Map<String, List<List<BinaryObservation>>> result =
            new LinkedHashMap<>();
        indexed.forEach((stratum, clusters) -> result.put(
            stratum,
            clusters.values().stream().map(List::copyOf).toList()
        ));
        return result;
    }

    /**
     * Kish effective sample size at the primary-sampling-unit level, summed
     * across strata. This is the design-aware N that belongs beside the
     * stratified PSU bootstrap: rows inside one campaign/cluster are never
     * counted as independent observations merely because their item weights
     * differ.
     */
    private static double stratifiedPsuEffectiveSampleSize(
        Map<String, List<List<BinaryObservation>>> strata
    ) {
        double result = 0;
        for (List<List<BinaryObservation>> clusters : strata.values()) {
            double totalClusterWeight = 0;
            double squaredClusterWeight = 0;
            for (List<BinaryObservation> cluster : clusters) {
                double clusterWeight = cluster.stream()
                    .mapToDouble(BinaryObservation::weight)
                    .sum();
                totalClusterWeight += clusterWeight;
                squaredClusterWeight += clusterWeight * clusterWeight;
            }
            if (squaredClusterWeight > 0) {
                result += totalClusterWeight * totalClusterWeight
                    / squaredClusterWeight;
            }
        }
        return result;
    }

    private static Map<String, List<List<PairedCorrectness>>>
    pairedClustersByStratum(List<PairedCorrectness> pairs) {
        Map<String, Map<String, List<PairedCorrectness>>> indexed =
            new LinkedHashMap<>();
        for (PairedCorrectness pair : pairs) {
            indexed.computeIfAbsent(
                    pair.stratum(), ignored -> new LinkedHashMap<>()
                )
                .computeIfAbsent(
                    pair.clusterId(), ignored -> new ArrayList<>()
                )
                .add(pair);
        }
        Map<String, List<List<PairedCorrectness>>> result =
            new LinkedHashMap<>();
        indexed.forEach((stratum, clusters) -> result.put(
            stratum,
            clusters.values().stream().map(List::copyOf).toList()
        ));
        return result;
    }

    private static Map<String, List<List<PairedBinaryObservation>>>
    pairedBinaryClustersByStratum(List<PairedBinaryObservation> pairs) {
        Map<String, Map<String, List<PairedBinaryObservation>>> indexed =
            new LinkedHashMap<>();
        for (PairedBinaryObservation pair : pairs) {
            indexed.computeIfAbsent(
                    pair.stratum(), ignored -> new LinkedHashMap<>()
                )
                .computeIfAbsent(
                    pair.clusterId(), ignored -> new ArrayList<>()
                )
                .add(pair);
        }
        Map<String, List<List<PairedBinaryObservation>>> result =
            new LinkedHashMap<>();
        indexed.forEach((stratum, clusters) -> result.put(
            stratum,
            clusters.values().stream().map(List::copyOf).toList()
        ));
        return result;
    }

    private static WeightedCells weightedCells(
        List<BinaryObservation> observations
    ) {
        WeightedCells result = new WeightedCells();
        observations.forEach(result::add);
        return result;
    }

    private static void addPair(
        WeightedCells baseline,
        WeightedCells candidate,
        PairedBinaryObservation pair
    ) {
        baseline.add(
            pair.oraclePositive(), pair.baselinePrediction(), pair.weight()
        );
        candidate.add(
            pair.oraclePositive(), pair.candidatePrediction(), pair.weight()
        );
    }

    private static Ratio ratio(
        MetricCode metric,
        WeightedCells cells,
        double fBeta
    ) {
        return switch (metric) {
            case ACCURACY -> new Ratio(
                cells.truePositive + cells.trueNegative, cells.evaluated()
            );
            case PRECISION -> new Ratio(
                cells.truePositive, cells.truePositive + cells.falsePositive
            );
            case RECALL -> new Ratio(cells.truePositive, cells.oraclePositive);
            case SPECIFICITY -> new Ratio(
                cells.trueNegative, cells.oracleNegative
            );
            case FALSE_POSITIVE_RATE -> new Ratio(
                cells.falsePositive, cells.oracleNegative
            );
            case FALSE_NEGATIVE_RATE -> new Ratio(
                cells.oraclePositive - cells.truePositive,
                cells.oraclePositive
            );
            case FALSE_DISCOVERY_RATE -> new Ratio(
                cells.falsePositive, cells.truePositive + cells.falsePositive
            );
            case COVERAGE -> new Ratio(cells.evaluated(), cells.totalWeight);
            case DECISION_COVERAGE -> new Ratio(
                cells.decided(), cells.totalWeight
            );
            case ABSTAIN_RATE -> new Ratio(cells.abstained, cells.totalWeight);
            case ERROR_RATE -> new Ratio(cells.errors, cells.totalWeight);
            case MISSING_RATE -> new Ratio(cells.missing, cells.totalWeight);
            case F1 -> new Ratio(
                2 * cells.truePositive,
                2 * cells.truePositive
                    + (cells.oraclePositive - cells.truePositive)
                    + cells.falsePositive
            );
            case F_BETA -> {
                double betaSquared = fBeta * fBeta;
                double numerator = (1 + betaSquared) * cells.truePositive;
                yield new Ratio(
                    numerator,
                    numerator
                        + betaSquared * (
                            cells.oraclePositive - cells.truePositive
                        )
                        + cells.falsePositive
                );
            }
            default -> throw new IllegalArgumentException(
                "not a binary ratio metric: " + metric
            );
        };
    }

    private static List<MetricCode> binaryRatioMetrics(double fBeta) {
        if (Double.compare(fBeta, 1.0) == 0) {
            return BASE_BINARY_RATIO_METRICS;
        }
        List<MetricCode> result = new ArrayList<>(BASE_BINARY_RATIO_METRICS);
        result.add(MetricCode.F_BETA);
        return List.copyOf(result);
    }

    private static boolean isBinaryRatioMetric(MetricCode metric) {
        return BASE_BINARY_RATIO_METRICS.contains(metric)
            || metric == MetricCode.F_BETA;
    }

    private static boolean usesFullTechnicalPopulation(MetricCode metric) {
        return switch (metric) {
            case COVERAGE, DECISION_COVERAGE, ABSTAIN_RATE,
                 ERROR_RATE, MISSING_RATE -> true;
            default -> false;
        };
    }

    private static boolean qualityResultAvailable(PredictedClass prediction) {
        return prediction != PredictedClass.MISSING
            && prediction != PredictedClass.ERROR;
    }

    private static void requireBeta(double beta) {
        if (!Double.isFinite(beta) || beta <= 0) {
            throw new IllegalArgumentException("beta must be positive");
        }
    }

    private static MetricDirection direction(MetricCode metric) {
        return switch (metric) {
            case FALSE_POSITIVE_RATE, FALSE_NEGATIVE_RATE,
                 FALSE_DISCOVERY_RATE, ABSTAIN_RATE, ERROR_RATE,
                 MISSING_RATE -> MetricDirection.LOWER_IS_BETTER;
            default -> MetricDirection.HIGHER_IS_BETTER;
        };
    }

    private static MetricEstimateV2 weightedUnavailable(
        MetricCode metric,
        MetricDirection direction,
        MetricStatus status,
        double numerator,
        double denominator,
        int sampleSize,
        double effectiveSampleSize,
        double confidenceLevel,
        String samplingDesignDigest,
        String reasonCode
    ) {
        return new MetricEstimateV2(
            metric,
            direction,
            status,
            null,
            numerator,
            denominator,
            sampleSize,
            effectiveSampleSize,
            confidenceLevel,
            ConfidenceInterval.unavailable(
                "STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
            ),
            true,
            "INVERSE_PROBABILITY_HAJEK",
            WEIGHTED_VARIANCE_METHOD,
            samplingDesignDigest,
            reasonCode
        );
    }

    private static MetricEstimateV2 unweightedBootstrapUnavailable(
        MetricEstimateV2 point,
        double confidenceLevel,
        String reasonCode
    ) {
        return new MetricEstimateV2(
            point.metric(),
            point.direction(),
            MetricStatus.INSUFFICIENT_EVIDENCE,
            null,
            point.numerator(),
            point.denominator(),
            point.sampleSize(),
            null,
            confidenceLevel,
            ConfidenceInterval.unavailable(
                "UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
            ),
            false,
            null,
            "UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP_V1",
            null,
            reasonCode
        );
    }

    private record Ratio(double numerator, double denominator) {
    }

    private static final class WeightedCells {
        private double truePositive;
        private double falsePositive;
        private double trueNegative;
        private double falseNegative;
        private double abstained;
        private double missing;
        private double errors;
        private double oraclePositive;
        private double oracleNegative;
        private double totalWeight;

        private void add(BinaryObservation observation) {
            add(
                observation.oraclePositive(),
                observation.prediction(),
                observation.weight()
            );
        }

        private void add(
            boolean oraclePositiveValue,
            PredictedClass prediction,
            double weight
        ) {
            totalWeight += weight;
            if (prediction != PredictedClass.MISSING
                && prediction != PredictedClass.ERROR) {
                if (oraclePositiveValue) oraclePositive += weight;
                else oracleNegative += weight;
            }
            switch (prediction) {
                case POSITIVE -> {
                    if (oraclePositiveValue) truePositive += weight;
                    else falsePositive += weight;
                }
                case NEGATIVE -> {
                    if (oraclePositiveValue) falseNegative += weight;
                    else trueNegative += weight;
                }
                case ABSTAIN -> abstained += weight;
                case MISSING -> missing += weight;
                case ERROR -> errors += weight;
            }
        }

        private double evaluated() {
            return truePositive + falsePositive + trueNegative + falseNegative
                + abstained;
        }

        private double decided() {
            return truePositive + falsePositive + trueNegative + falseNegative;
        }
    }

    private static BootstrapDifference insufficientBootstrap(
        int replications,
        int undefined,
        long seed,
        String reasonCode
    ) {
        return new BootstrapDifference(
            MetricStatus.INSUFFICIENT_EVIDENCE,
            null,
            ConfidenceInterval.unavailable("PAIRED_PERCENTILE_BOOTSTRAP"),
            replications,
            undefined,
            seed,
            "java.util.SplittableRandom-v1",
            reasonCode
        );
    }

    private static double accuracyDifference(List<PairedCorrectness> pairs) {
        double baseline = 0;
        double candidate = 0;
        double total = 0;
        for (PairedCorrectness pair : pairs) {
            total += pair.weight();
            if (pair.baselineCorrect()) baseline += pair.weight();
            if (pair.candidateCorrect()) candidate += pair.weight();
        }
        return candidate / total - baseline / total;
    }

    private static Double nominalAlpha(List<List<String>> units) {
        double observedDisagreement = 0;
        double observedPairs = 0;
        Map<String, Integer> categoryCounts = new LinkedHashMap<>();
        int ratingCount = 0;
        for (List<String> ratings : units) {
            for (String rating : ratings) {
                if (rating == null || rating.isBlank()) continue;
                categoryCounts.merge(rating, 1, Integer::sum);
                ratingCount++;
            }
            for (int left = 0; left < ratings.size(); left++) {
                for (int right = left + 1; right < ratings.size(); right++) {
                    String a = ratings.get(left);
                    String b = ratings.get(right);
                    if (a == null || b == null) continue;
                    observedPairs++;
                    if (!a.equals(b)) observedDisagreement++;
                }
            }
        }
        if (observedPairs == 0 || ratingCount < 2) return null;
        double disagreement = observedDisagreement / observedPairs;
        final int totalRatingCount = ratingCount;
        double agreementByChance = categoryCounts.values().stream()
            .mapToDouble(count -> {
                double probability = (double) count / totalRatingCount;
                return probability * probability;
            })
            .sum();
        double expectedDisagreement = 1 - agreementByChance;
        if (expectedDisagreement == 0) return null;
        return 1 - disagreement / expectedDisagreement;
    }

    private static double percentile(double[] sorted, double probability) {
        if (sorted.length == 1) return sorted[0];
        double position = probability * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) return sorted[lower];
        double fraction = position - lower;
        return sorted[lower] * (1 - fraction) + sorted[upper] * fraction;
    }

    private static double criticalValue(double confidenceLevel) {
        if (!(confidenceLevel > 0 && confidenceLevel < 1)) {
            throw new IllegalArgumentException("confidenceLevel must be in (0,1)");
        }
        return STANDARD_NORMAL.inverseCumulativeProbability(
            1 - (1 - confidenceLevel) / 2
        );
    }

    private static void requireProbability(double value, String field) {
        if (!Double.isFinite(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException(field + " must be in [0,1]");
        }
    }
}
