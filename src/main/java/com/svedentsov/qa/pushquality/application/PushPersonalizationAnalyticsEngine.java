package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ArmLift;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ArmOutcomeAggregate;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadiness;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessFacts;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .IncrementalLiftReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationRequest;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeSample;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ReportStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .TargetPolicyWeight;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.LIFT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.OFFLINE_POLICY_VERSION;

/**
 * Conservative causal and off-policy estimators over immutable logged facts.
 */
@Component
public final class PushPersonalizationAnalyticsEngine {

    public static final long MINIMUM_LIFT_ARM_SAMPLE = 200;
    public static final long MINIMUM_OPE_SAMPLE = 1_000;
    public static final long MINIMUM_BANDIT_DECISIONS = 10_000;
    public static final long MINIMUM_BANDIT_ACTION_DECISIONS = 1_000;

    private static final int SCALE = 12;
    private static final BigDecimal MINIMUM_SUPPORT =
            new BigDecimal("0.95");
    private static final BigDecimal MINIMUM_OUTCOME_COVERAGE =
            new BigDecimal("0.80");
    private static final BigDecimal MINIMUM_PROPENSITY =
            new BigDecimal("0.05");
    private static final BigDecimal MINIMUM_EFFECTIVE_SAMPLE =
            new BigDecimal("500");
    private static final BigDecimal MAXIMUM_CLIPPED_FRACTION =
            new BigDecimal("0.20");

    public IncrementalLiftReport lift(
            Experiment experiment,
            OutcomeType outcomeType,
            List<ArmOutcomeAggregate> aggregates,
            Instant generatedAt
    ) {
        Objects.requireNonNull(experiment, "experiment");
        Objects.requireNonNull(outcomeType, "outcomeType");
        List<ArmOutcomeAggregate> values = List.copyOf(aggregates);
        ArmOutcomeAggregate control = values.stream()
                .filter(ArmOutcomeAggregate::noSend)
                .findFirst()
                .orElse(null);
        if (control == null) {
            return new IncrementalLiftReport(
                    LIFT_VERSION,
                    ReportStatus.NO_CONTROL,
                    experiment.id(),
                    outcomeType,
                    null,
                    values.stream()
                            .map(value -> arm(value, null))
                            .toList(),
                    List.of("NO_SEND_CONTROL_MISSING"),
                    generatedAt
            );
        }

        List<ArmLift> arms = values.stream()
                .sorted(Comparator.comparing(
                        ArmOutcomeAggregate::armCode
                ))
                .map(value -> arm(value, control))
                .toList();
        boolean enough = values.stream().allMatch(
                value -> value.assignedCount()
                        >= MINIMUM_LIFT_ARM_SAMPLE
                        && value.observedCount()
                        >= MINIMUM_LIFT_ARM_SAMPLE
                        && value.observedCount() * 100
                        >= value.assignedCount() * 80
        );
        List<String> reasons = enough
                ? List.of()
                : List.of(
                        "MINIMUM_200_AND_80_PERCENT_OUTCOME_COVERAGE_"
                                + "PER_ARM_REQUIRED"
                );
        return new IncrementalLiftReport(
                LIFT_VERSION,
                enough
                        ? ReportStatus.READY
                        : ReportStatus.INSUFFICIENT_DATA,
                experiment.id(),
                outcomeType,
                control.armCode(),
                arms,
                reasons,
                generatedAt
        );
    }

    public OfflinePolicyEvaluationReport evaluatePolicy(
            OfflinePolicyEvaluationRequest request,
            List<OutcomeSample> samples,
            Instant generatedAt
    ) {
        Objects.requireNonNull(request, "request");
        List<OutcomeSample> values = List.copyOf(samples);
        Map<String, BigDecimal> target = new LinkedHashMap<>();
        request.targetPolicy().forEach(
                weight -> target.put(
                        weight.actionRef(),
                        weight.probability()
                )
        );

        BigDecimal weightedReward = BigDecimal.ZERO;
        BigDecimal weightSum = BigDecimal.ZERO;
        BigDecimal weightSquareSum = BigDecimal.ZERO;
        BigDecimal maximumWeight = BigDecimal.ZERO;
        long supported = 0;
        long matched = 0;
        long clipped = 0;
        for (OutcomeSample sample : values) {
            BigDecimal targetProbability =
                    target.get(sample.actionRef());
            if (targetProbability == null
                    || targetProbability.signum() == 0) {
                continue;
            }
            supported++;
            if (sample.outcomeValue() == null) {
                continue;
            }
            matched++;
            BigDecimal rawWeight = targetProbability.divide(
                    sample.loggedPropensity(),
                    SCALE,
                    RoundingMode.HALF_EVEN
            );
            maximumWeight = maximumWeight.max(rawWeight);
            BigDecimal weight = rawWeight.min(
                    request.maximumImportanceWeight()
            );
            if (weight.compareTo(rawWeight) < 0) {
                clipped++;
            }
            BigDecimal reward = sample.outcomeValue();
            weightedReward = weightedReward.add(
                    weight.multiply(reward)
            );
            weightSum = weightSum.add(weight);
            weightSquareSum = weightSquareSum.add(
                    weight.multiply(weight)
            );
        }

        BigDecimal support = values.isEmpty()
                ? BigDecimal.ZERO
                : ratio(supported, values.size());
        BigDecimal outcomeCoverage = supported == 0
                ? BigDecimal.ZERO
                : ratio(matched, supported);
        BigDecimal ips = matched == 0
                ? null
                : weightedReward.divide(
                        BigDecimal.valueOf(matched),
                        SCALE,
                        RoundingMode.HALF_EVEN
                );
        BigDecimal snips = weightSum.signum() == 0
                ? null
                : weightedReward.divide(
                        weightSum,
                        SCALE,
                        RoundingMode.HALF_EVEN
                );
        BigDecimal effective = weightSquareSum.signum() == 0
                ? BigDecimal.ZERO
                : weightSum.multiply(weightSum).divide(
                        weightSquareSum,
                        SCALE,
                        RoundingMode.HALF_EVEN
                );
        BigDecimal clippedFraction = matched == 0
                ? BigDecimal.ZERO
                : ratio(clipped, matched);

        List<String> blockers = new ArrayList<>();
        if (matched < MINIMUM_OPE_SAMPLE) {
            blockers.add(
                    "MINIMUM_1000_OBSERVED_MATURE_DECISIONS_REQUIRED"
            );
        }
        if (support.compareTo(MINIMUM_SUPPORT) < 0) {
            blockers.add("TARGET_POLICY_SUPPORT_BELOW_95_PERCENT");
        }
        if (outcomeCoverage.compareTo(
                MINIMUM_OUTCOME_COVERAGE
        ) < 0) {
            blockers.add("OUTCOME_COVERAGE_BELOW_80_PERCENT");
        }
        if (effective.compareTo(MINIMUM_EFFECTIVE_SAMPLE) < 0) {
            blockers.add("EFFECTIVE_SAMPLE_SIZE_BELOW_500");
        }
        if (clippedFraction.compareTo(
                MAXIMUM_CLIPPED_FRACTION
        ) > 0) {
            blockers.add("IMPORTANCE_WEIGHT_CLIPPING_ABOVE_20_PERCENT");
        }
        ReportStatus status;
        if (supported == 0) {
            status = ReportStatus.NO_OVERLAP;
        } else if (blockers.isEmpty()) {
            status = ReportStatus.READY;
        } else {
            status = ReportStatus.INSUFFICIENT_DATA;
        }
        return new OfflinePolicyEvaluationReport(
                OFFLINE_POLICY_VERSION,
                status,
                request.experimentId(),
                request.outcomeType(),
                request.targetPolicyVersion(),
                values.size(),
                supported,
                matched,
                support,
                outcomeCoverage,
                ips,
                snips,
                effective,
                maximumWeight,
                clippedFraction,
                blockers,
                generatedAt
        );
    }

    public BanditReadiness readiness(
            Experiment experiment,
            BanditReadinessFacts facts,
            Instant evaluatedAt
    ) {
        Objects.requireNonNull(experiment, "experiment");
        Objects.requireNonNull(facts, "facts");
        BigDecimal outcomeCoverage = facts.decisionCount() == 0
                ? BigDecimal.ZERO
                : ratio(
                        facts.outcomeCount(),
                        facts.decisionCount()
                );
        BigDecimal effective = effectiveSampleSize(facts);
        List<String> blockers = new ArrayList<>();
        if (facts.decisionCount() < MINIMUM_BANDIT_DECISIONS) {
            blockers.add("MINIMUM_10000_DECISIONS_REQUIRED");
        }
        if (facts.minimumActionDecisionCount()
                < MINIMUM_BANDIT_ACTION_DECISIONS) {
            blockers.add("MINIMUM_1000_DECISIONS_PER_ACTION_REQUIRED");
        }
        if (outcomeCoverage.compareTo(
                MINIMUM_OUTCOME_COVERAGE
        ) < 0) {
            blockers.add("OUTCOME_COVERAGE_BELOW_80_PERCENT");
        }
        if (facts.minimumLoggedPropensity().compareTo(
                MINIMUM_PROPENSITY
        ) < 0) {
            blockers.add("LOGGED_PROPENSITY_BELOW_5_PERCENT");
        }
        if (effective.compareTo(MINIMUM_EFFECTIVE_SAMPLE) < 0) {
            blockers.add("EFFECTIVE_SAMPLE_SIZE_BELOW_500");
        }
        if (facts.activePolicy() && !blockers.isEmpty()) {
            blockers.add("ACTIVE_POLICY_SUSPENDED");
        }
        return new BanditReadiness(
                !blockers.isEmpty()
                        ? BanditReadinessStatus.NOT_READY
                        : facts.activePolicy()
                                ? BanditReadinessStatus.ACTIVE
                                : BanditReadinessStatus.READY,
                experiment.id(),
                facts.decisionCount(),
                facts.minimumActionDecisionCount(),
                outcomeCoverage,
                facts.minimumLoggedPropensity(),
                effective,
                blockers,
                evaluatedAt
        );
    }

    private static ArmLift arm(
            ArmOutcomeAggregate value,
            ArmOutcomeAggregate control
    ) {
        BigDecimal mean = mean(value);
        if (control == null || value.noSend()) {
            return new ArmLift(
                    value.armCode(),
                    value.actionRef(),
                    value.noSend(),
                    value.assignedCount(),
                    value.observedCount(),
                    mean,
                    value.noSend() ? BigDecimal.ZERO : null,
                    value.noSend() ? BigDecimal.ZERO : null,
                    value.noSend() ? BigDecimal.ZERO : null,
                    value.noSend() ? BigDecimal.ZERO : null
            );
        }
        BigDecimal controlMean = mean(control);
        if (mean == null || controlMean == null) {
            return new ArmLift(
                    value.armCode(),
                    value.actionRef(),
                    false,
                    value.assignedCount(),
                    value.observedCount(),
                    mean,
                    null,
                    null,
                    null,
                    null
            );
        }
        BigDecimal lift = mean.subtract(controlMean);
        double standardError = Math.sqrt(
                varianceOfMean(value) + varianceOfMean(control)
        );
        BigDecimal error = decimal(standardError);
        BigDecimal margin = decimal(1.96 * standardError);
        return new ArmLift(
                value.armCode(),
                value.actionRef(),
                false,
                value.assignedCount(),
                value.observedCount(),
                mean,
                lift,
                error,
                lift.subtract(margin),
                lift.add(margin)
        );
    }

    private static BigDecimal mean(ArmOutcomeAggregate value) {
        if (value.observedCount() == 0
                || value.outcomeSum() == null) {
            return null;
        }
        return value.outcomeSum().divide(
                BigDecimal.valueOf(value.observedCount()),
                SCALE,
                RoundingMode.HALF_EVEN
        );
    }

    private static double varianceOfMean(
            ArmOutcomeAggregate value
    ) {
        if (value.observedCount() < 2
                || value.outcomeSum() == null
                || value.outcomeSquareSum() == null) {
            return 0.0;
        }
        double count = value.observedCount();
        double sum = value.outcomeSum().doubleValue();
        double squareSum = value.outcomeSquareSum().doubleValue();
        double sampleVariance = Math.max(
                0.0,
                (squareSum - sum * sum / count) / (count - 1.0)
        );
        return sampleVariance / count;
    }

    private static BigDecimal effectiveSampleSize(
            BanditReadinessFacts facts
    ) {
        if (facts.importanceWeightSum() == null
                || facts.importanceWeightSquareSum() == null
                || facts.importanceWeightSquareSum().signum() == 0) {
            return BigDecimal.ZERO;
        }
        return facts.importanceWeightSum()
                .multiply(facts.importanceWeightSum())
                .divide(
                        facts.importanceWeightSquareSum(),
                        SCALE,
                        RoundingMode.HALF_EVEN
                );
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        if (denominator == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(numerator).divide(
                BigDecimal.valueOf(denominator),
                SCALE,
                RoundingMode.HALF_EVEN
        );
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value)
                .setScale(SCALE, RoundingMode.HALF_EVEN)
                .stripTrailingZeros();
    }
}
