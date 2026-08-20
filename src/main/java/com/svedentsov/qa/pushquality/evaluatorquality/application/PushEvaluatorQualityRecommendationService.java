package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.Recommendation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.SourceEffect;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalGateFinding;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Server-authoritative recommendation precedence and technical hard gates. */
public final class PushEvaluatorQualityRecommendationService {

    private static final Set<CostAttributionStatus> COST_BLOCKING = Set.of(
        CostAttributionStatus.PARTIAL,
        CostAttributionStatus.NOT_CONFIGURED,
        CostAttributionStatus.UNAVAILABLE
    );

    public record RecommendationInput(
        UUID policyVersionId,
        ComparisonType comparisonType,
        boolean comparable,
        boolean labelQualityPassed,
        boolean statisticallySufficient,
        int remainingLabels,
        TechnicalPolicy technicalPolicy,
        Map<EvidenceSource, TechnicalObservation> baselineTechnical,
        Map<EvidenceSource, TechnicalObservation> candidateTechnical,
        List<SourceEffect> effects,
        String contentHash
    ) {
        public RecommendationInput {
            Objects.requireNonNull(policyVersionId, "policyVersionId");
            Objects.requireNonNull(comparisonType, "comparisonType");
            Objects.requireNonNull(technicalPolicy, "technicalPolicy");
            baselineTechnical = baselineTechnical == null
                ? Map.of() : Map.copyOf(baselineTechnical);
            candidateTechnical = candidateTechnical == null
                ? Map.of() : Map.copyOf(candidateTechnical);
            effects = effects == null ? List.of() : List.copyOf(effects);
            if (remainingLabels < 0) {
                throw new IllegalArgumentException("remainingLabels must be non-negative");
            }
        }
    }

    public Recommendation recommend(RecommendationInput input) {
        Objects.requireNonNull(input, "input");
        List<TechnicalGateFinding> technicalFindings = technicalFindings(input);
        List<String> reasons = new ArrayList<>();
        RecommendationStatus status;
        if (!input.comparable()) {
            status = RecommendationStatus.INCOMPARABLE;
            reasons.add("POPULATION_OR_LINEAGE_INCOMPARABLE");
        } else if (!input.labelQualityPassed()) {
            status = RecommendationStatus.LABEL_QUALITY_BLOCKED;
            reasons.add("INTER_REVIEWER_RELIABILITY_BELOW_GATE");
        } else if (!technicalFindings.isEmpty()) {
            status = RecommendationStatus.TECHNICAL_BLOCKED;
            technicalFindings.stream()
                .map(TechnicalGateFinding::reasonCode)
                .forEach(reasons::add);
        } else if (hasInsufficientMandatoryEffect(
            input.effects(), input.comparisonType()
        )) {
            status = RecommendationStatus.INSUFFICIENT_EVIDENCE;
            reasons.add(input.remainingLabels() > 0
                ? "ADDITIONAL_ADJUDICATED_LABELS_REQUIRED"
                : "MANDATORY_METRIC_NOT_DEFINED");
        } else if (hasFloorViolation(input.effects())) {
            status = RecommendationStatus.QUALITY_BELOW_FLOOR;
            reasons.add("MANDATORY_SOURCE_QUALITY_BELOW_ABSOLUTE_FLOOR");
        } else if (input.comparisonType() == ComparisonType.INITIAL_BASELINE) {
            if (!allFloorsDemonstrated(input.effects())) {
                status = RecommendationStatus.INSUFFICIENT_EVIDENCE;
                reasons.add("ABSOLUTE_FLOOR_NOT_DEMONSTRATED");
            } else if (!input.statisticallySufficient()) {
                status = RecommendationStatus.INSUFFICIENT_EVIDENCE;
                reasons.add(input.remainingLabels() > 0
                    ? "ADDITIONAL_ADJUDICATED_LABELS_REQUIRED"
                    : "CI_WIDTH_OR_DENOMINATOR_TARGET_NOT_MET");
            } else {
                status = RecommendationStatus.INITIAL_BASELINE_READY;
                reasons.add("BOTH_EVIDENCE_SOURCES_PASS_INITIAL_FLOORS");
            }
        } else if (!input.statisticallySufficient()) {
            status = RecommendationStatus.INSUFFICIENT_EVIDENCE;
            reasons.add(input.remainingLabels() > 0
                ? "ADDITIONAL_ADJUDICATED_LABELS_REQUIRED"
                : "MANDATORY_METRIC_NOT_DEFINED");
        } else if (hasRegression(input.effects())) {
            status = RecommendationStatus.REGRESSION_LIKELY;
            reasons.add("REGRESSION_MARGIN_CROSSED_IN_MANDATORY_SOURCE");
        } else if (isImprovement(input.effects())) {
            status = RecommendationStatus.IMPROVEMENT_LIKELY;
            reasons.add("PRIMARY_IMPROVEMENT_WITH_ALL_GUARDS_NON_INFERIOR");
        } else if (isEquivalent(input.effects())) {
            status = RecommendationStatus.NO_MATERIAL_CHANGE;
            reasons.add("ALL_MANDATORY_EFFECTS_WITHIN_EQUIVALENCE_BANDS");
        } else {
            status = RecommendationStatus.INCONCLUSIVE_OR_MIXED;
            reasons.add("MANDATORY_EFFECTS_ARE_MIXED_OR_INCONCLUSIVE");
        }
        return new Recommendation(
            status,
            input.policyVersionId(),
            List.copyOf(new LinkedHashSet<>(reasons)),
            technicalFindings,
            input.effects(),
            input.remainingLabels(),
            input.contentHash()
        );
    }

    public List<TechnicalGateFinding> technicalFindings(
        RecommendationInput input
    ) {
        List<TechnicalGateFinding> findings = new ArrayList<>();
        for (EvidenceSource source : EvidenceSource.values()) {
            TechnicalObservation candidate = input.candidateTechnical().get(source);
            if (candidate == null) {
                findings.add(finding(
                    "MANDATORY_" + source + "_TECHNICAL_EVIDENCE_MISSING",
                    source, MetricCode.COVERAGE, null, null, 1.0
                ));
                continue;
            }
            TechnicalObservation baseline = input.baselineTechnical().get(source);
            double coverageFloor = source == EvidenceSource.GOLDEN
                ? 1.0 : input.technicalPolicy().coverageFloor();
            if (candidate.coverage() < coverageFloor) {
                findings.add(finding(
                    "COVERAGE_BELOW_FLOOR", source, MetricCode.COVERAGE,
                    baseline == null ? null : baseline.coverage(),
                    candidate.coverage(), coverageFloor
                ));
            }
            if (baseline != null) {
                double allowedDrop = source == EvidenceSource.PRODUCTION
                    ? 0.0 : input.technicalPolicy().allowedCoverageDrop();
                if (candidate.coverage() + allowedDrop < baseline.coverage()) {
                    findings.add(finding(
                        "COVERAGE_REGRESSED", source, MetricCode.COVERAGE,
                        baseline.coverage(), candidate.coverage(), allowedDrop
                    ));
                }
            }
            if (candidate.decisionCoverage()
                < input.technicalPolicy().decisionCoverageFloor()) {
                findings.add(finding(
                    "DECISION_COVERAGE_BELOW_FLOOR", source,
                    MetricCode.DECISION_COVERAGE,
                    baseline == null ? null : baseline.decisionCoverage(),
                    candidate.decisionCoverage(),
                    input.technicalPolicy().decisionCoverageFloor()
                ));
            }
            if (baseline != null) {
                double allowedDrop = source == EvidenceSource.PRODUCTION
                    ? 0.0 : input.technicalPolicy().allowedDecisionCoverageDrop();
                if (candidate.decisionCoverage() + allowedDrop
                    < baseline.decisionCoverage()) {
                    findings.add(finding(
                        "DECISION_COVERAGE_REGRESSED", source,
                        MetricCode.DECISION_COVERAGE,
                        baseline.decisionCoverage(), candidate.decisionCoverage(),
                        allowedDrop
                    ));
                }
            }
            if (candidate.abstainRate()
                > input.technicalPolicy().abstainRateCeiling()) {
                findings.add(finding(
                    "ABSTAIN_RATE_ABOVE_CEILING", source,
                    MetricCode.ABSTAIN_RATE,
                    baseline == null ? null : baseline.abstainRate(),
                    candidate.abstainRate(),
                    input.technicalPolicy().abstainRateCeiling()
                ));
            }
            if (baseline != null && candidate.abstainRate()
                > baseline.abstainRate()
                    + input.technicalPolicy().allowedAbstainRateIncrease()) {
                findings.add(finding(
                    "ABSTAIN_RATE_REGRESSED", source,
                    MetricCode.ABSTAIN_RATE,
                    baseline.abstainRate(), candidate.abstainRate(),
                    input.technicalPolicy().allowedAbstainRateIncrease()
                ));
            }
            if (candidate.missingRows()
                > input.technicalPolicy().unexpectedMissingCeiling()) {
                findings.add(finding(
                    "UNEXPECTED_MISSING_ROWS", source, MetricCode.MISSING_RATE,
                    baseline == null ? null : (double) baseline.missingRows(),
                    (double) candidate.missingRows(),
                    (double) input.technicalPolicy().unexpectedMissingCeiling()
                ));
            }
            if (candidate.errorRows()
                > input.technicalPolicy().unexpectedErrorCeiling()) {
                findings.add(finding(
                    "UNEXPECTED_ERROR_ROWS", source, MetricCode.ERROR_RATE,
                    baseline == null ? null : (double) baseline.errorRows(),
                    (double) candidate.errorRows(),
                    (double) input.technicalPolicy().unexpectedErrorCeiling()
                ));
            }
            if (input.technicalPolicy().costGateRequired()
                && COST_BLOCKING.contains(candidate.costAttributionStatus())) {
                findings.add(finding(
                    "COST_ATTRIBUTION_" + candidate.costAttributionStatus(),
                    source, MetricCode.COST, null, null, null
                ));
            }
            hardSloFindings(input.technicalPolicy(), candidate, findings);
        }
        return findings.stream()
            .sorted(Comparator
                .comparing(TechnicalGateFinding::source)
                .thenComparing(TechnicalGateFinding::metric)
                .thenComparing(TechnicalGateFinding::reasonCode))
            .toList();
    }

    private static void hardSloFindings(
        TechnicalPolicy policy,
        TechnicalObservation candidate,
        List<TechnicalGateFinding> findings
    ) {
        policy.hardSlos().entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> {
                MetricEstimateV2 estimate = candidate.metrics().get(entry.getKey());
                if (estimate == null || estimate.status() != MetricStatus.DEFINED) {
                    findings.add(finding(
                        "REQUIRED_SLO_METRIC_UNAVAILABLE",
                        candidate.source(), entry.getKey(), null, null,
                        entry.getValue()
                    ));
                    return;
                }
                boolean breached = estimate.direction()
                    == MetricDirection.LOWER_IS_BETTER
                    ? estimate.value() > entry.getValue()
                    : estimate.value() < entry.getValue();
                if (breached) {
                    findings.add(finding(
                        "HARD_SLO_BREACHED",
                        candidate.source(), entry.getKey(), null,
                        estimate.value(), entry.getValue()
                    ));
                }
            });
    }

    private static TechnicalGateFinding finding(
        String reason,
        EvidenceSource source,
        MetricCode metric,
        Double baseline,
        Double candidate,
        Double threshold
    ) {
        return new TechnicalGateFinding(
            reason, source, metric, true, baseline, candidate, threshold
        );
    }

    private static boolean hasInsufficientMandatoryEffect(
        List<SourceEffect> effects,
        ComparisonType comparisonType
    ) {
        EnumMap<EvidenceSource, Boolean> sourceSeen = new EnumMap<>(
            EvidenceSource.class
        );
        for (SourceEffect effect : effects) {
            if (!effect.mandatory()) continue;
            sourceSeen.put(effect.source(), true);
            if (effect.status() != MetricStatus.DEFINED
                || effect.candidate() == null
                || effect.candidateInterval().lower() == null
                || (comparisonType == ComparisonType.PAIR
                    && (effect.delta() == null
                        || effect.deltaInterval().lower() == null))) {
                return true;
            }
        }
        return !sourceSeen.keySet().containsAll(Set.of(
            EvidenceSource.GOLDEN,
            EvidenceSource.PRODUCTION
        ));
    }

    private static boolean hasFloorViolation(List<SourceEffect> effects) {
        return effects.stream().filter(SourceEffect::mandatory)
            .anyMatch(effect -> effect.direction() == MetricDirection.HIGHER_IS_BETTER
                ? effect.candidateInterval().upper() < effect.absoluteFloor()
                : effect.candidateInterval().lower() > effect.absoluteFloor());
    }

    private static boolean allFloorsDemonstrated(List<SourceEffect> effects) {
        List<SourceEffect> mandatory = effects.stream()
            .filter(SourceEffect::mandatory)
            .toList();
        if (mandatory.isEmpty()) return false;
        boolean bothSources = mandatory.stream().map(SourceEffect::source)
            .collect(java.util.stream.Collectors.toSet())
            .containsAll(Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION));
        return bothSources && mandatory.stream().allMatch(effect ->
            effect.direction() == MetricDirection.HIGHER_IS_BETTER
                ? effect.candidateInterval().lower() >= effect.absoluteFloor()
                : effect.candidateInterval().upper() <= effect.absoluteFloor()
        );
    }

    private static boolean hasRegression(List<SourceEffect> effects) {
        return effects.stream().filter(SourceEffect::mandatory)
            .anyMatch(effect -> effect.direction() == MetricDirection.HIGHER_IS_BETTER
                ? effect.deltaInterval().upper() < -effect.regressionMargin()
                : effect.deltaInterval().lower() > effect.regressionMargin());
    }

    private static boolean isImprovement(List<SourceEffect> effects) {
        List<SourceEffect> mandatory = effects.stream()
            .filter(SourceEffect::mandatory)
            .toList();
        boolean primaryImproved = mandatory.stream()
            .filter(SourceEffect::primary)
            .anyMatch(effect -> effect.direction() == MetricDirection.HIGHER_IS_BETTER
                ? effect.deltaInterval().lower() > effect.improvementMargin()
                : effect.deltaInterval().upper() < -effect.improvementMargin());
        boolean allNonInferior = mandatory.stream()
            .allMatch(effect -> effect.direction() == MetricDirection.HIGHER_IS_BETTER
                ? effect.deltaInterval().lower() >= -effect.regressionMargin()
                : effect.deltaInterval().upper() <= effect.regressionMargin());
        boolean bothSources = mandatory.stream().map(SourceEffect::source)
            .collect(java.util.stream.Collectors.toSet())
            .containsAll(Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION));
        return primaryImproved && allNonInferior && bothSources;
    }

    private static boolean isEquivalent(List<SourceEffect> effects) {
        List<SourceEffect> mandatory = effects.stream()
            .filter(SourceEffect::mandatory)
            .toList();
        if (mandatory.isEmpty()) return false;
        boolean bothSources = mandatory.stream().map(SourceEffect::source)
            .collect(java.util.stream.Collectors.toSet())
            .containsAll(Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION));
        return bothSources && mandatory.stream().allMatch(effect ->
            effect.deltaInterval().lower() >= -effect.equivalenceHalfWidth()
                && effect.deltaInterval().upper() <= effect.equivalenceHalfWidth()
        );
    }
}
