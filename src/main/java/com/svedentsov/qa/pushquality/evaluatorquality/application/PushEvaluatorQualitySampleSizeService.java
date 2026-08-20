package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.MandatorySliceFloor;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PilotJointCell;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityStatistics.SampleSizeTarget;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import org.apache.commons.math3.distribution.NormalDistribution;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Policy-driven sample-size calculation from an immutable aggregate pilot. */
public final class PushEvaluatorQualitySampleSizeService {

    public static final String METHOD_VERSION =
        "push-evaluator-quality-sample-size-v3";

    private static final NormalDistribution STANDARD_NORMAL =
        new NormalDistribution();

    public record PilotSnapshot(
        ComparisonType mode,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed,
        List<PilotJointCell> jointCells
    ) {
        public PilotSnapshot {
            Objects.requireNonNull(mode, "mode");
            if (!Double.isFinite(designEffect) || designEffect < 1) {
                throw new IllegalArgumentException("designEffect must be at least 1");
            }
            if (!Double.isFinite(expectedUsableFraction)
                || expectedUsableFraction <= 0
                || expectedUsableFraction > 1) {
                throw new IllegalArgumentException(
                    "expectedUsableFraction must be in (0,1]"
                );
            }
            if (simulationReplications < 1_000
                || simulationReplications > 100_000) {
                throw new IllegalArgumentException(
                    "simulationReplications must be in [1000,100000]"
                );
            }
            jointCells = jointCells == null ? List.of() : List.copyOf(jointCells);
            int observed = jointCells.stream().mapToInt(PilotJointCell::count).sum();
            if (observed < 20) {
                throw new IllegalArgumentException(
                    "at least 20 pilot observations are required"
                );
            }
            if (mode == ComparisonType.PAIR && jointCells.stream().anyMatch(
                cell -> cell.baselinePrediction() == null)) {
                throw new IllegalArgumentException(
                    "PAIR pilot requires a baseline prediction in every cell"
                );
            }
            if (mode == ComparisonType.INITIAL_BASELINE
                && jointCells.stream().anyMatch(cell ->
                    cell.baselinePrediction() != null)) {
                throw new IllegalArgumentException(
                    "INITIAL_BASELINE pilot forbids baseline predictions"
                );
            }
            long unique = jointCells.stream().map(cell ->
                cell.stratum() + "|" + cell.oraclePositive() + "|"
                    + Objects.toString(cell.baselinePrediction(), "NONE") + "|"
                    + cell.candidatePrediction()
            ).distinct().count();
            if (unique != jointCells.size()) {
                throw new IllegalArgumentException("pilot joint cells must be unique");
            }
        }

        public PilotSnapshot(
            double designEffect,
            double expectedUsableFraction,
            int simulationReplications,
            long deterministicSeed,
            List<PilotJointCell> jointCells
        ) {
            this(
                ComparisonType.PAIR, designEffect, expectedUsableFraction,
                simulationReplications, deterministicSeed, jointCells
            );
        }

        public int observed() {
            return jointCells.stream().mapToInt(PilotJointCell::count).sum();
        }
    }

    public record TargetPlan(
        int target,
        int observed,
        int remaining,
        String methodVersion,
        Map<MetricCode, SampleSizeTarget> perMetric,
        Map<String, SampleSizeTarget> perMandatorySlice
    ) {
        public TargetPlan {
            perMetric = Map.copyOf(perMetric);
            perMandatorySlice = Map.copyOf(perMandatorySlice);
        }
    }

    private final PushEvaluatorQualityStatistics statistics;

    public PushEvaluatorQualitySampleSizeService() {
        this(new PushEvaluatorQualityStatistics());
    }

    PushEvaluatorQualitySampleSizeService(
        PushEvaluatorQualityStatistics statistics
    ) {
        this.statistics = Objects.requireNonNull(statistics, "statistics");
    }

    public TargetPlan calculate(PolicyDraft policy, PilotSnapshot pilot) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(pilot, "pilot");
        return pilot.mode() == ComparisonType.PAIR
            ? calculatePair(policy, pilot)
            : calculateInitialBaseline(policy, pilot);
    }

    private TargetPlan calculatePair(PolicyDraft policy, PilotSnapshot pilot) {
        LinkedHashSet<MetricCode> metrics = new LinkedHashSet<>();
        metrics.add(policy.primaryMetric());
        metrics.addAll(policy.guardMetrics());
        Map<MetricCode, SampleSizeTarget> targets = new LinkedHashMap<>();
        for (MetricCode metric : metrics) {
            Double mde = policy.statisticalPolicy()
                .minimumDetectableDeltas().get(metric);
            if (mde == null) {
                throw new IllegalArgumentException(
                    "pilot target requires metric-specific MDE for " + metric
                );
            }
            targets.put(metric, nonlinear(metric)
                ? monteCarlo(
                    policy, pilot, pilot.jointCells(), metric, mde, 1.0, 0L
                )
                : mcnemar(
                    policy, pilot, pilot.jointCells(), metric, mde, 1.0
                ));
        }
        Map<String, SampleSizeTarget> sliceTargets = new LinkedHashMap<>();
        for (MandatorySliceFloor floor : policy.mandatorySliceFloors()) {
            List<PilotJointCell> cells = pilot.jointCells().stream()
                .filter(cell -> floor.sliceCode().equals(cell.stratum()))
                .toList();
            int sliceObserved = cells.stream().mapToInt(PilotJointCell::count).sum();
            if (sliceObserved < 20) {
                throw new IllegalArgumentException(
                    "mandatory slice pilot requires at least 20 observations: "
                        + floor.sliceCode()
                );
            }
            double sliceFraction = (double) sliceObserved / pilot.observed();
            for (var source : floor.sources().stream().sorted().toList()) {
                String key = source + ":" + floor.sliceCode() + ":"
                    + floor.metric();
                long salt = Integer.toUnsignedLong(key.hashCode());
                sliceTargets.put(key, nonlinear(floor.metric())
                    ? monteCarlo(
                        policy, pilot, cells, floor.metric(),
                        floor.minimumDetectableDelta(), sliceFraction, salt
                    )
                    : mcnemar(
                        policy, pilot, cells, floor.metric(),
                        floor.minimumDetectableDelta(), sliceFraction
                    ));
            }
        }
        int target = java.util.stream.Stream.concat(
                targets.values().stream(), sliceTargets.values().stream()
            )
            .mapToInt(SampleSizeTarget::target).max()
            .orElseThrow(() -> new IllegalArgumentException(
                "policy must define at least one mandatory metric"
            ));
        if (target > 100_000) {
            throw new IllegalArgumentException(
                "calculated sample target exceeds operational limit"
            );
        }
        return new TargetPlan(
            target, pilot.observed(), Math.max(0, target - pilot.observed()),
            METHOD_VERSION, targets, sliceTargets
        );
    }

    private TargetPlan calculateInitialBaseline(
        PolicyDraft policy,
        PilotSnapshot pilot
    ) {
        LinkedHashSet<MetricCode> metrics = new LinkedHashSet<>();
        metrics.add(policy.primaryMetric());
        metrics.addAll(policy.guardMetrics());
        Map<MetricCode, SampleSizeTarget> targets = new LinkedHashMap<>();
        for (MetricCode metric : metrics) {
            MetricThreshold threshold = requiredThreshold(policy, metric);
            double mde = requiredMde(policy, metric);
            targets.put(metric, oneSample(
                policy, pilot, pilot.jointCells(), metric, threshold, mde, 1.0
            ));
        }
        Map<String, SampleSizeTarget> slices = new LinkedHashMap<>();
        for (MandatorySliceFloor floor : policy.mandatorySliceFloors()) {
            List<PilotJointCell> cells = pilot.jointCells().stream()
                .filter(cell -> floor.sliceCode().equals(cell.stratum()))
                .toList();
            int observed = cells.stream().mapToInt(PilotJointCell::count).sum();
            if (observed < 20) {
                throw new IllegalArgumentException(
                    "mandatory slice pilot requires at least 20 observations: "
                        + floor.sliceCode()
                );
            }
            double fraction = (double) observed / pilot.observed();
            for (var source : floor.sources().stream().sorted().toList()) {
                String key = source + ":" + floor.sliceCode() + ":"
                    + floor.metric();
                slices.put(key, oneSample(
                    policy, pilot, cells, floor.metric(), floor.threshold(),
                    floor.minimumDetectableDelta(), fraction
                ));
            }
        }
        int target = java.util.stream.Stream.concat(
                targets.values().stream(), slices.values().stream()
            )
            .mapToInt(SampleSizeTarget::target).max()
            .orElseThrow(() -> new IllegalArgumentException(
                "policy must define at least one mandatory metric"
            ));
        if (target > 100_000) {
            throw new IllegalArgumentException(
                "calculated sample target exceeds operational limit"
            );
        }
        return new TargetPlan(
            target, pilot.observed(), Math.max(0, target - pilot.observed()),
            METHOD_VERSION + ":INITIAL_BASELINE", targets, slices
        );
    }

    private SampleSizeTarget oneSample(
        PolicyDraft policy,
        PilotSnapshot pilot,
        List<PilotJointCell> cells,
        MetricCode metric,
        MetricThreshold threshold,
        double minimumDetectableDelta,
        double sliceFraction
    ) {
        InitialRate rate = initialRate(metric, cells, beta(policy.riskMode()));
        double alpha = policy.statisticalPolicy().alpha();
        double power = policy.statisticalPolicy().power();
        double boundary = threshold.absoluteFloor();
        if (!(boundary >= 0 && boundary <= 1)) {
            throw new IllegalArgumentException(
                "absolute floor/ceiling must be in [0,1] for " + metric
            );
        }
        MetricDirection direction = direction(metric);
        double alternative = direction == MetricDirection.HIGHER_IS_BETTER
            ? Math.min(1 - 1e-9, boundary + minimumDetectableDelta)
            : Math.max(1e-9, boundary - minimumDetectableDelta);
        double effect = Math.abs(alternative - boundary);
        if (!(effect > 0)) {
            throw new IllegalArgumentException(
                "MDE cannot be demonstrated at the configured boundary for "
                    + metric
            );
        }
        double zAlpha = STANDARD_NORMAL.inverseCumulativeProbability(
            1 - alpha / 2
        );
        double zPower = STANDARD_NORMAL.inverseCumulativeProbability(power);
        double powerTarget = Math.pow(
            zAlpha * Math.sqrt(boundary * (1 - boundary))
                + zPower * Math.sqrt(alternative * (1 - alternative)),
            2
        ) / (effect * effect);
        double variance = Math.max(
            rate.value() * (1 - rate.value()),
            boundary * (1 - boundary)
        );
        double ciTarget = zAlpha * zAlpha * variance
            / Math.pow(threshold.maximumCiHalfWidth(), 2);
        double positiveTarget = threshold.minimumPositiveDenominator() == 0
            ? 0 : threshold.minimumPositiveDenominator()
                / Math.max(rate.oraclePositiveFraction(), 1e-9);
        double negativeTarget = threshold.minimumNegativeDenominator() == 0
            ? 0 : threshold.minimumNegativeDenominator()
                / Math.max(1 - rate.oraclePositiveFraction(), 1e-9);
        double denominatorAdjusted = Math.max(powerTarget, ciTarget)
            / Math.max(rate.relevantFraction(), 1e-9);
        double raw = Math.max(
            denominatorAdjusted, Math.max(positiveTarget, negativeTarget)
        );
        int target = (int) Math.ceil(
            raw * pilot.designEffect()
                / (pilot.expectedUsableFraction() * sliceFraction)
        );
        return new SampleSizeTarget(
            target, pilot.observed(), Math.max(0, target - pilot.observed()),
            alpha, power, minimumDetectableDelta, pilot.designEffect(),
            "INITIAL_BASELINE_ONE_SAMPLE_ABSOLUTE_FLOOR_CI_V1:" + metric
        );
    }

    private static MetricThreshold requiredThreshold(
        PolicyDraft policy,
        MetricCode metric
    ) {
        MetricThreshold value = policy.thresholds().get(metric);
        if (value == null) {
            throw new IllegalArgumentException(
                "pilot target requires threshold for " + metric
            );
        }
        return value;
    }

    private static double requiredMde(PolicyDraft policy, MetricCode metric) {
        Double value = policy.statisticalPolicy()
            .minimumDetectableDeltas().get(metric);
        if (value == null || !Double.isFinite(value)
            || value <= 0 || value >= 1) {
            throw new IllegalArgumentException(
                "pilot target requires metric-specific MDE for " + metric
            );
        }
        return value;
    }

    private static InitialRate initialRate(
        MetricCode metric,
        List<PilotJointCell> cells,
        double fBeta
    ) {
        double tp = 0, fp = 0, tn = 0, fn = 0;
        double abstain = 0, missing = 0, error = 0, total = 0;
        for (PilotJointCell cell : cells) {
            double count = cell.count();
            total += count;
            switch (cell.candidatePrediction()) {
                case POSITIVE -> {
                    if (cell.oraclePositive()) tp += count;
                    else fp += count;
                }
                case NEGATIVE -> {
                    if (cell.oraclePositive()) fn += count;
                    else tn += count;
                }
                case ABSTAIN -> abstain += count;
                case MISSING -> missing += count;
                case ERROR -> error += count;
            }
        }
        double positives = tp + fn + (cells.stream()
            .filter(PilotJointCell::oraclePositive)
            .filter(cell -> cell.candidatePrediction() == PredictedClass.ABSTAIN
                || cell.candidatePrediction() == PredictedClass.MISSING
                || cell.candidatePrediction() == PredictedClass.ERROR)
            .mapToInt(PilotJointCell::count).sum());
        double denominator;
        double numerator;
        double relevantCount;
        switch (metric) {
            case ACCURACY -> {
                numerator = tp + tn; denominator = total; relevantCount = total;
            }
            case PRECISION -> {
                numerator = tp; denominator = tp + fp; relevantCount = denominator;
            }
            case RECALL -> {
                numerator = tp; denominator = tp + fn; relevantCount = denominator;
            }
            case SPECIFICITY -> {
                numerator = tn; denominator = tn + fp; relevantCount = denominator;
            }
            case FALSE_POSITIVE_RATE -> {
                numerator = fp; denominator = tn + fp; relevantCount = denominator;
            }
            case FALSE_NEGATIVE_RATE -> {
                numerator = fn; denominator = tp + fn; relevantCount = denominator;
            }
            case FALSE_DISCOVERY_RATE -> {
                numerator = fp; denominator = tp + fp; relevantCount = denominator;
            }
            case F1 -> {
                numerator = 2 * tp;
                denominator = 2 * tp + fp + fn;
                relevantCount = tp + fp + fn;
            }
            case F_BETA -> {
                double beta2 = fBeta * fBeta;
                numerator = (1 + beta2) * tp;
                denominator = (1 + beta2) * tp + beta2 * fn + fp;
                relevantCount = tp + fp + fn;
            }
            case COVERAGE -> {
                numerator = total - missing - error;
                denominator = total;
                relevantCount = total;
            }
            case DECISION_COVERAGE -> {
                numerator = tp + fp + tn + fn;
                denominator = total;
                relevantCount = total;
            }
            case ABSTAIN_RATE -> {
                numerator = abstain; denominator = total; relevantCount = total;
            }
            case ERROR_RATE -> {
                numerator = error; denominator = total; relevantCount = total;
            }
            case MISSING_RATE -> {
                numerator = missing; denominator = total; relevantCount = total;
            }
            default -> throw new IllegalArgumentException(
                "unsupported initial-baseline sample-size metric: " + metric
            );
        }
        if (!(denominator > 0) || !(total > 0)) {
            throw new IllegalArgumentException(
                "pilot has no relevant denominator for " + metric
            );
        }
        return new InitialRate(
            numerator / denominator,
            relevantCount / total,
            positives / total
        );
    }

    private static MetricDirection direction(MetricCode metric) {
        return switch (metric) {
            case FALSE_POSITIVE_RATE, FALSE_NEGATIVE_RATE,
                 FALSE_DISCOVERY_RATE, ABSTAIN_RATE, ERROR_RATE,
                 MISSING_RATE -> MetricDirection.LOWER_IS_BETTER;
            default -> MetricDirection.HIGHER_IS_BETTER;
        };
    }

    private record InitialRate(
        double value,
        double relevantFraction,
        double oraclePositiveFraction
    ) {
    }

    private SampleSizeTarget monteCarlo(
        PolicyDraft policy,
        PilotSnapshot pilot,
        List<PilotJointCell> cells,
        MetricCode metric,
        double mde,
        double sliceFraction,
        long seedSalt
    ) {
        return statistics.monteCarloPairedMetricSampleSizeTarget(
            pilot.observed(), metric, cells, mde,
            policy.statisticalPolicy().alpha(),
            policy.statisticalPolicy().power(),
            pilot.designEffect(), pilot.expectedUsableFraction() * sliceFraction,
            pilot.simulationReplications(), pilot.deterministicSeed() ^ seedSalt,
            beta(policy.riskMode())
        );
    }

    private SampleSizeTarget mcnemar(
        PolicyDraft policy,
        PilotSnapshot pilot,
        List<PilotJointCell> cells,
        MetricCode metric,
        double mde,
        double sliceFraction
    ) {
        int relevantCount = 0;
        int baselineEvents = 0;
        int discordant = 0;
        for (PilotJointCell cell : cells) {
            if (!relevant(metric, cell.oraclePositive())) continue;
            relevantCount += cell.count();
            boolean baseline = event(
                metric, cell.oraclePositive(), cell.baselinePrediction()
            );
            boolean candidate = event(
                metric, cell.oraclePositive(), cell.candidatePrediction()
            );
            if (baseline) baselineEvents += cell.count();
            if (baseline != candidate) discordant += cell.count();
        }
        if (relevantCount == 0) {
            throw new IllegalArgumentException(
                "pilot has no relevant denominator for " + metric
            );
        }
        int selectedCount = cells.stream().mapToInt(PilotJointCell::count).sum();
        double relevantFraction = (double) relevantCount / selectedCount;
        return statistics.pairedSampleSizeTarget(
            pilot.observed(),
            (double) baselineEvents / relevantCount,
            (double) discordant / relevantCount,
            mde,
            policy.statisticalPolicy().alpha(),
            policy.statisticalPolicy().power(),
            pilot.designEffect(),
            pilot.expectedUsableFraction() * sliceFraction * relevantFraction
        );
    }

    private static boolean nonlinear(MetricCode metric) {
        return metric == MetricCode.PRECISION
            || metric == MetricCode.FALSE_DISCOVERY_RATE
            || metric == MetricCode.F1
            || metric == MetricCode.F_BETA;
    }

    private static boolean relevant(MetricCode metric, boolean oraclePositive) {
        return switch (metric) {
            case RECALL, FALSE_NEGATIVE_RATE -> oraclePositive;
            case SPECIFICITY, FALSE_POSITIVE_RATE -> !oraclePositive;
            case ACCURACY, COVERAGE, DECISION_COVERAGE, ABSTAIN_RATE,
                 ERROR_RATE, MISSING_RATE -> true;
            default -> throw new IllegalArgumentException(
                "unsupported paired power metric: " + metric
            );
        };
    }

    private static boolean event(
        MetricCode metric,
        boolean oraclePositive,
        PredictedClass prediction
    ) {
        return switch (metric) {
            case ACCURACY -> oraclePositive
                ? prediction == PredictedClass.POSITIVE
                : prediction == PredictedClass.NEGATIVE;
            case RECALL -> prediction == PredictedClass.POSITIVE;
            case FALSE_NEGATIVE_RATE -> prediction != PredictedClass.POSITIVE;
            case SPECIFICITY -> prediction == PredictedClass.NEGATIVE;
            case FALSE_POSITIVE_RATE -> prediction == PredictedClass.POSITIVE;
            case COVERAGE -> prediction != PredictedClass.MISSING
                && prediction != PredictedClass.ERROR;
            case DECISION_COVERAGE -> prediction == PredictedClass.POSITIVE
                || prediction == PredictedClass.NEGATIVE;
            case ABSTAIN_RATE -> prediction == PredictedClass.ABSTAIN;
            case ERROR_RATE -> prediction == PredictedClass.ERROR;
            case MISSING_RATE -> prediction == PredictedClass.MISSING;
            default -> throw new IllegalArgumentException(
                "unsupported paired power metric: " + metric
            );
        };
    }

    private static double beta(RiskMode riskMode) {
        return switch (riskMode) {
            case BALANCED -> 1.0;
            case FN_SENSITIVE -> 2.0;
            case FP_SENSITIVE -> 0.5;
        };
    }
}
