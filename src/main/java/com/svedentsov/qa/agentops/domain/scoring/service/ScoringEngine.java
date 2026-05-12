package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.GroupScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricImpactMode;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.MissingDataPolicy;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScoringEngine {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final MetricNormalizationService normalizationService;
    private final MetricAggregationService aggregationService;
    private final HardGateEvaluator hardGateEvaluator;
    private final MetricThresholdEvaluator thresholdEvaluator;
    private final VerdictResolver verdictResolver;

    public ScoringResult calculate(UUID modelVersionId, List<ScoringMetricRule> rules, Map<String, BigDecimal> metricValues) {
        return calculate(modelVersionId, rules, metricValues, null);
    }

    public ScoringResult calculateAggregated(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            Map<String, List<BigDecimal>> metricValues
    ) {
        return calculateAggregated(modelVersionId, rules, metricValues, null);
    }

    public ScoringResult calculateAggregated(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            Map<String, List<BigDecimal>> metricValues,
            ScoreVerdictThresholds verdictThresholds
    ) {
        if (metricValues == null) {
            throw new IllegalArgumentException("Значения метрик обязательны");
        }

        Map<String, BigDecimal> aggregatedValues = new LinkedHashMap<>();
        metricValues.forEach((metricCode, values) ->
                aggregatedValues.put(metricCode, aggregationService.aggregate(values, aggregationFor(rules, metricCode))));
        return calculate(modelVersionId, rules, aggregatedValues, verdictThresholds);
    }

    public ScoringResult calculate(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> metricValues,
            ScoreVerdictThresholds verdictThresholds
    ) {
        return calculate(modelVersionId, rules, metricValues, verdictThresholds, ScoringSettings.defaults());
    }

    public ScoringResult calculate(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> metricValues,
            ScoreVerdictThresholds verdictThresholds,
            ScoringSettings scoringSettings
    ) {
        if (rules == null || rules.isEmpty()) {
            throw new IllegalArgumentException("В версии модели нет включенных правил метрик");
        }
        if (metricValues == null) {
            throw new IllegalArgumentException("Значения метрик обязательны");
        }

        ScoringSettings settings = scoringSettings == null ? ScoringSettings.defaults() : scoringSettings;
        MissingDataPolicy missingDataPolicy = settings.safeMissingDataPolicy();
        List<ScoringMetricRule> sortedRules = rules.stream()
                .sorted(Comparator.comparingInt(ScoringMetricRule::sortOrder))
                .toList();
        BigDecimal reweightDenominator = reweightDenominator(sortedRules, metricValues, settings);
        long equalWeightRuleCount = equalWeightRuleCount(sortedRules, metricValues, settings);
        List<MetricScore> metricScores = new ArrayList<>();
        List<HardGateResult> hardGateResults = new ArrayList<>();
        BigDecimal totalScore = BigDecimal.ZERO;

        for (ScoringMetricRule rule : sortedRules) {
            BigDecimal rawValue = metricValues.get(rule.metricCode());
            MetricImpactMode impactMode = MetricImpactMode.fromCode(rule.impactMode());
            boolean normalizationApplied = shouldNormalize(rule, settings);
            BigDecimal normalizedScore = normalize(rule, rawValue, settings, normalizationApplied);
            BigDecimal effectiveWeight = effectiveWeight(rule, rawValue, impactMode, settings, reweightDenominator, equalWeightRuleCount);
            BigDecimal impactFactor = impactFactor(rule, impactMode, settings);
            BigDecimal contribution = normalizedScore == null
                    ? BigDecimal.ZERO
                    : normalizedScore.multiply(effectiveWeight).multiply(impactFactor).setScale(4, RoundingMode.HALF_UP);

            totalScore = totalScore.add(contribution);

            if (rule.hardGate()) {
                hardGateResults.add(hardGateEvaluator.evaluate(rule, rawValue));
            }

            metricScores.add(MetricScore.builder()
                    .metricId(rule.metricId())
                    .metricCode(rule.metricCode())
                    .metricName(rule.metricName())
                    .groupCode(rule.groupCode())
                    .groupName(rule.groupName())
                    .rawValue(rawValue)
                    .normalizedScore(normalizedScore)
                    .weightPercent(rule.weightPercent())
                    .effectiveWeightPercent(effectiveWeight)
                    .contribution(contribution)
                    .status(resolveMetricStatus(rule, rawValue, missingDataPolicy))
                    .impactMode(impactMode.name())
                    .scenarioTypes(rule.scenarioTypes() == null ? List.of() : List.copyOf(rule.scenarioTypes()))
                    .normalizationApplied(normalizationApplied)
                    .hardGate(rule.hardGate())
                    .reason(reason(rule, rawValue, missingDataPolicy, impactMode))
                    .build());
        }

        boolean hardGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isBlockGate(result));
        boolean failGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isFailGate(result));
        boolean conditionalGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isConditionalGate(result.gateMode()));
        boolean hasMetricData = metricScores.stream().anyMatch(score -> score.rawValue() != null);
        BigDecimal finalScore = totalScore.min(ONE_HUNDRED).setScale(settings.safeRoundingScale(), RoundingMode.HALF_UP);

        return ScoringResult.builder()
                .modelVersionId(modelVersionId)
                .totalScore(finalScore)
                .verdict(verdictResolver.resolve(finalScore, hardGateFailed, failGateFailed, conditionalGateFailed, hasMetricData, verdictThresholds))
                .groupScores(List.of())
                .metricScores(List.copyOf(metricScores))
                .hardGateResults(List.copyOf(hardGateResults))
                .build();
    }

    public ScoringResult calculateGrouped(
            UUID modelVersionId,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            Map<String, BigDecimal> metricValues,
            ScoreVerdictThresholds verdictThresholds,
            ScoringSettings scoringSettings
    ) {
        if (groupRules == null || groupRules.isEmpty()) {
            return calculate(modelVersionId, metricRules, metricValues, verdictThresholds, scoringSettings);
        }
        if (metricRules == null || metricRules.isEmpty()) {
            throw new IllegalArgumentException("В версии модели нет включенных правил метрик");
        }
        if (metricValues == null) {
            throw new IllegalArgumentException("Значения метрик обязательны");
        }

        ScoringSettings settings = scoringSettings == null ? ScoringSettings.defaults() : scoringSettings;
        MissingDataPolicy missingDataPolicy = settings.safeMissingDataPolicy();
        List<ScoringGroupRule> sortedGroups = groupRules.stream()
                .sorted(Comparator.comparingInt(ScoringGroupRule::sortOrder))
                .toList();
        List<ScoringMetricRule> sortedMetrics = metricRules.stream()
                .sorted(Comparator.comparingInt(ScoringMetricRule::sortOrder))
                .toList();
        List<GroupDraft> drafts = sortedGroups.stream()
                .map(group -> buildGroupDraft(group, sortedMetrics, metricValues, settings, missingDataPolicy))
                .toList();
        BigDecimal groupReweightDenominator = groupReweightDenominator(drafts, settings);
        long equalWeightGroupCount = equalWeightGroupCount(drafts, settings);

        List<GroupScore> groupScores = new ArrayList<>();
        List<MetricScore> metricScores = new ArrayList<>();
        List<HardGateResult> hardGateResults = new ArrayList<>();
        BigDecimal totalScore = BigDecimal.ZERO;

        for (GroupDraft draft : drafts) {
            ScoringGroupRule group = draft.group();
            MetricImpactMode groupImpactMode = MetricImpactMode.fromCode(group.impactMode());
            BigDecimal groupEffectiveWeight = groupEffectiveWeight(
                    group,
                    draft.normalizedScore(),
                    groupImpactMode,
                    settings,
                    groupReweightDenominator,
                    equalWeightGroupCount
            );
            BigDecimal groupImpactFactor = switch (groupImpactMode) {
                case FULL -> BigDecimal.ONE;
                case PARTIAL -> safeImpactFactor(group.impactWeightFactor(), settings.safePartialImpactFactor());
                case OBSERVABILITY_ONLY -> BigDecimal.ZERO;
            };
            BigDecimal groupContribution = draft.normalizedScore() == null
                    ? BigDecimal.ZERO
                    : draft.normalizedScore()
                    .multiply(groupEffectiveWeight)
                    .multiply(groupImpactFactor)
                    .setScale(4, RoundingMode.HALF_UP);

            totalScore = totalScore.add(groupContribution);
            if (group.hardGate()) {
                hardGateResults.add(groupHardGateResult(group, draft.normalizedScore()));
            }
            hardGateResults.addAll(draft.metricHardGateResults());
            groupScores.add(GroupScore.builder()
                    .groupId(group.groupId())
                    .groupCode(group.groupCode())
                    .groupName(group.groupName())
                    .rawValue(draft.rawScore())
                    .normalizedScore(draft.normalizedScore())
                    .weightPercent(group.weightPercent())
                    .effectiveWeightPercent(groupEffectiveWeight)
                    .contribution(groupContribution)
                    .status(resolveGroupStatus(group, draft.normalizedScore(), missingDataPolicy))
                    .impactMode(groupImpactMode.name())
                    .scenarioTypes(group.scenarioTypes() == null ? List.of() : List.copyOf(group.scenarioTypes()))
                    .normalizationApplied(draft.normalizationApplied())
                    .hardGate(group.hardGate())
                    .reason(groupReason(group, draft.normalizedScore(), missingDataPolicy, groupImpactMode))
                    .build());
            metricScores.addAll(distributeGroupContribution(
                    draft.metricScores(),
                    groupContribution,
                    groupEffectiveWeight,
                    groupImpactFactor
            ));
        }

        boolean hardGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isBlockGate(result));
        boolean failGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isFailGate(result));
        boolean conditionalGateFailed = hardGateResults.stream()
                .anyMatch(result -> !result.passed() && isConditionalGate(result.gateMode()));
        boolean hasMetricData = metricScores.stream().anyMatch(score -> score.rawValue() != null);
        BigDecimal finalScore = totalScore.min(ONE_HUNDRED).setScale(settings.safeRoundingScale(), RoundingMode.HALF_UP);

        return ScoringResult.builder()
                .modelVersionId(modelVersionId)
                .totalScore(finalScore)
                .verdict(verdictResolver.resolve(finalScore, hardGateFailed, failGateFailed, conditionalGateFailed, hasMetricData, verdictThresholds))
                .groupScores(List.copyOf(groupScores))
                .metricScores(List.copyOf(metricScores))
                .hardGateResults(List.copyOf(hardGateResults))
                .build();
    }

    private GroupDraft buildGroupDraft(
            ScoringGroupRule group,
            List<ScoringMetricRule> allRules,
            Map<String, BigDecimal> metricValues,
            ScoringSettings settings,
            MissingDataPolicy missingDataPolicy
    ) {
        List<ScoringMetricRule> groupRules = allRules.stream()
                .filter(rule -> group.groupId() != null && group.groupId().equals(rule.groupId()))
                .toList();
        BigDecimal reweightDenominator = reweightDenominator(groupRules, metricValues, settings);
        long equalWeightRuleCount = equalWeightRuleCount(groupRules, metricValues, settings);
        List<MetricScore> metricScores = new ArrayList<>();
        List<HardGateResult> hardGateResults = new ArrayList<>();

        for (ScoringMetricRule rule : groupRules) {
            BigDecimal rawValue = metricValues.get(rule.metricCode());
            MetricImpactMode impactMode = MetricImpactMode.fromCode(rule.impactMode());
            boolean normalizationApplied = shouldNormalize(rule, settings);
            BigDecimal normalizedScore = normalize(rule, rawValue, settings, normalizationApplied);
            BigDecimal effectiveWeight = effectiveWeight(rule, rawValue, impactMode, settings, reweightDenominator, equalWeightRuleCount);
            BigDecimal impactFactor = impactFactor(rule, impactMode, settings);
            BigDecimal localContribution = normalizedScore == null
                    ? BigDecimal.ZERO
                    : normalizedScore.multiply(effectiveWeight).multiply(impactFactor).setScale(4, RoundingMode.HALF_UP);

            if (rule.hardGate()) {
                hardGateResults.add(hardGateEvaluator.evaluate(rule, rawValue));
            }
            metricScores.add(MetricScore.builder()
                    .metricId(rule.metricId())
                    .metricCode(rule.metricCode())
                    .metricName(rule.metricName())
                    .groupCode(rule.groupCode())
                    .groupName(rule.groupName())
                    .rawValue(rawValue)
                    .normalizedScore(normalizedScore)
                    .weightPercent(rule.weightPercent())
                    .effectiveWeightPercent(effectiveWeight)
                    .contribution(localContribution)
                    .status(resolveMetricStatus(rule, rawValue, missingDataPolicy))
                    .impactMode(impactMode.name())
                    .scenarioTypes(rule.scenarioTypes() == null ? List.of() : List.copyOf(rule.scenarioTypes()))
                    .normalizationApplied(normalizationApplied)
                    .hardGate(rule.hardGate())
                    .reason(reason(rule, rawValue, missingDataPolicy, impactMode))
                    .build());
        }

        List<BigDecimal> normalizedMetricScores = metricScores.stream()
                .map(MetricScore::normalizedScore)
                .filter(score -> score != null)
                .toList();
        BigDecimal rawGroupScore = clampRatio(aggregationService.aggregate(normalizedMetricScores, group.aggregation()));
        boolean normalizationApplied = groupNormalizationApplied(group, settings);
        BigDecimal normalizedGroupScore = normalizeGroup(group, rawGroupScore, normalizationApplied);
        return new GroupDraft(group, metricScores, hardGateResults, rawGroupScore, normalizedGroupScore, normalizationApplied);
    }

    private List<MetricScore> distributeGroupContribution(
            List<MetricScore> localScores,
            BigDecimal groupContribution,
            BigDecimal groupEffectiveWeight,
            BigDecimal groupImpactFactor
    ) {
        BigDecimal localContributionTotal = localScores.stream()
                .map(score -> valueOrZero(score.contribution()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return localScores.stream()
                .map(score -> {
                    BigDecimal finalContribution = localContributionTotal.compareTo(BigDecimal.ZERO) == 0
                            ? BigDecimal.ZERO
                            : groupContribution.multiply(valueOrZero(score.contribution()))
                            .divide(localContributionTotal, 4, RoundingMode.HALF_UP);
                    BigDecimal finalEffectiveWeight = score.effectiveWeightPercent() == null
                            ? null
                            : score.effectiveWeightPercent()
                            .multiply(groupEffectiveWeight == null ? BigDecimal.ZERO : groupEffectiveWeight)
                            .multiply(groupImpactFactor == null ? BigDecimal.ZERO : groupImpactFactor)
                            .divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP)
                            .setScale(4, RoundingMode.HALF_UP);
                    return MetricScore.builder()
                            .metricId(score.metricId())
                            .metricCode(score.metricCode())
                            .metricName(score.metricName())
                            .groupCode(score.groupCode())
                            .groupName(score.groupName())
                            .rawValue(score.rawValue())
                            .normalizedScore(score.normalizedScore())
                            .weightPercent(score.weightPercent())
                            .effectiveWeightPercent(finalEffectiveWeight)
                            .contribution(finalContribution)
                            .status(score.status())
                            .impactMode(score.impactMode())
                            .scenarioTypes(score.scenarioTypes())
                            .normalizationApplied(score.normalizationApplied())
                            .hardGate(score.hardGate())
                            .reason(score.reason())
                            .build();
                })
                .toList();
    }

    private MetricScoreStatus resolveMetricStatus(ScoringMetricRule rule, BigDecimal rawValue, MissingDataPolicy missingDataPolicy) {
        if (rawValue == null) {
            if (missingDataPolicy == MissingDataPolicy.FAIL_METRIC
                    || (missingDataPolicy == MissingDataPolicy.BLOCK_IF_HARD_GATE && rule.hardGate())) {
                return MetricScoreStatus.FAIL;
            }
            return MetricScoreStatus.NO_DATA;
        }
        if (thresholdEvaluator.isFailing(rule, rawValue)) {
            return MetricScoreStatus.FAIL;
        }
        if (thresholdEvaluator.isWarning(rule, rawValue)) {
            return MetricScoreStatus.WARN;
        }
        return MetricScoreStatus.PASS;
    }

    private BigDecimal normalize(
            ScoringMetricRule rule,
            BigDecimal rawValue,
            ScoringSettings settings,
            boolean normalizationApplied
    ) {
        if (rawValue == null) {
            return null;
        }
        if (!normalizationApplied) {
            return directScore(rawValue);
        }
        return normalizationService.normalize(
                rawValue,
                rule.minValue(),
                rule.targetValue(),
                rule.failThreshold(),
                rule.direction(),
                normalizationStrategy(rule)
        );
    }

    private boolean shouldNormalize(ScoringMetricRule rule, ScoringSettings settings) {
        return settings.normalizationEnabled() && (rule.normalizationEnabled() == null || rule.normalizationEnabled());
    }

    private String normalizationStrategy(ScoringMetricRule rule) {
        if (rule.normalizationOverride() != null && !rule.normalizationOverride().isBlank()) {
            return rule.normalizationOverride();
        }
        return rule.normalization();
    }

    private BigDecimal directScore(BigDecimal rawValue) {
        BigDecimal value = rawValue;
        if (value.compareTo(BigDecimal.ONE) > 0 && value.compareTo(ONE_HUNDRED) <= 0) {
            value = value.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value.setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal effectiveWeight(
            ScoringMetricRule rule,
            BigDecimal rawValue,
            MetricImpactMode impactMode,
            ScoringSettings settings,
            BigDecimal reweightDenominator,
            long equalWeightRuleCount
    ) {
        if (!impactMode.contributesToScore()) {
            return BigDecimal.ZERO;
        }
        if (settings.safeMissingDataPolicy() == MissingDataPolicy.EXCLUDE_AND_REWEIGHT && rawValue == null) {
            return BigDecimal.ZERO;
        }
        if (!settings.weightingEnabled()) {
            if (equalWeightRuleCount <= 0) {
                return BigDecimal.ZERO;
            }
            return ONE_HUNDRED.divide(BigDecimal.valueOf(equalWeightRuleCount), 4, RoundingMode.HALF_UP);
        }
        BigDecimal configuredWeight = rule.weightPercent() == null ? BigDecimal.ZERO : rule.weightPercent();
        if (settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT) {
            return configuredWeight;
        }
        if (reweightDenominator.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return configuredWeight.multiply(ONE_HUNDRED).divide(reweightDenominator, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal impactFactor(ScoringMetricRule rule, MetricImpactMode impactMode, ScoringSettings settings) {
        return switch (impactMode) {
            case FULL -> BigDecimal.ONE;
            case PARTIAL -> safeImpactFactor(rule.impactWeightFactor(), settings.safePartialImpactFactor());
            case OBSERVABILITY_ONLY -> BigDecimal.ZERO;
        };
    }

    private BigDecimal safeImpactFactor(BigDecimal requested, BigDecimal fallback) {
        BigDecimal value = requested == null ? fallback : requested;
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }

    private BigDecimal reweightDenominator(
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> metricValues,
            ScoringSettings settings
    ) {
        if (settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT || !settings.weightingEnabled()) {
            return ONE_HUNDRED;
        }
        return rules.stream()
                .filter(rule -> MetricImpactMode.fromCode(rule.impactMode()).contributesToScore())
                .filter(rule -> metricValues.get(rule.metricCode()) != null)
                .map(rule -> rule.weightPercent() == null ? BigDecimal.ZERO : rule.weightPercent())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private long equalWeightRuleCount(
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> metricValues,
            ScoringSettings settings
    ) {
        if (settings.weightingEnabled()) {
            return 0;
        }
        return rules.stream()
                .filter(rule -> MetricImpactMode.fromCode(rule.impactMode()).contributesToScore())
                .filter(rule -> settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT
                        || metricValues.get(rule.metricCode()) != null)
                .count();
    }

    private BigDecimal groupEffectiveWeight(
            ScoringGroupRule group,
            BigDecimal normalizedScore,
            MetricImpactMode impactMode,
            ScoringSettings settings,
            BigDecimal reweightDenominator,
            long equalWeightGroupCount
    ) {
        if (!impactMode.contributesToScore()) {
            return BigDecimal.ZERO;
        }
        if (settings.safeMissingDataPolicy() == MissingDataPolicy.EXCLUDE_AND_REWEIGHT && normalizedScore == null) {
            return BigDecimal.ZERO;
        }
        if (!settings.weightingEnabled()) {
            if (equalWeightGroupCount <= 0) {
                return BigDecimal.ZERO;
            }
            return ONE_HUNDRED.divide(BigDecimal.valueOf(equalWeightGroupCount), 4, RoundingMode.HALF_UP);
        }
        BigDecimal configuredWeight = group.weightPercent() == null ? BigDecimal.ZERO : group.weightPercent();
        if (settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT) {
            return configuredWeight;
        }
        if (reweightDenominator.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return configuredWeight.multiply(ONE_HUNDRED).divide(reweightDenominator, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal groupReweightDenominator(List<GroupDraft> drafts, ScoringSettings settings) {
        if (settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT || !settings.weightingEnabled()) {
            return ONE_HUNDRED;
        }
        return drafts.stream()
                .filter(draft -> MetricImpactMode.fromCode(draft.group().impactMode()).contributesToScore())
                .filter(draft -> draft.normalizedScore() != null)
                .map(draft -> draft.group().weightPercent() == null ? BigDecimal.ZERO : draft.group().weightPercent())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private long equalWeightGroupCount(List<GroupDraft> drafts, ScoringSettings settings) {
        if (settings.weightingEnabled()) {
            return 0;
        }
        return drafts.stream()
                .filter(draft -> MetricImpactMode.fromCode(draft.group().impactMode()).contributesToScore())
                .filter(draft -> settings.safeMissingDataPolicy() != MissingDataPolicy.EXCLUDE_AND_REWEIGHT
                        || draft.normalizedScore() != null)
                .count();
    }

    private boolean groupNormalizationApplied(ScoringGroupRule group, ScoringSettings settings) {
        return settings.normalizationEnabled() && (group.normalizationEnabled() == null || group.normalizationEnabled());
    }

    private BigDecimal normalizeGroup(ScoringGroupRule group, BigDecimal rawValue, boolean normalizationApplied) {
        if (rawValue == null) {
            return null;
        }
        if (!normalizationApplied) {
            return directScore(rawValue);
        }
        return normalizationService.normalize(
                rawValue,
                group.minValue(),
                group.targetValue(),
                group.failThreshold(),
                MetricDirection.HIGHER_IS_BETTER,
                group.normalizationOverride() == null || group.normalizationOverride().isBlank()
                        ? "min_max"
                        : group.normalizationOverride()
        );
    }

    private HardGateResult groupHardGateResult(ScoringGroupRule group, BigDecimal normalizedScore) {
        if (normalizedScore == null) {
            return buildGroupHardGate(group, null, false, "Нет данных для жесткого правила группы");
        }
        BigDecimal failThreshold = group.failThreshold();
        boolean passed = failThreshold == null || normalizedScore.compareTo(failThreshold) >= 0;
        return buildGroupHardGate(
                group,
                normalizedScore,
                passed,
                passed ? "Жесткое правило группы пройдено" : "Критический порог группы нарушен"
        );
    }

    private HardGateResult buildGroupHardGate(
            ScoringGroupRule group,
            BigDecimal rawValue,
            boolean passed,
            String reason
    ) {
        return HardGateResult.builder()
                .groupId(group.groupId())
                .groupCode(group.groupCode())
                .groupName(group.groupName())
                .scope("group")
                .rawValue(rawValue)
                .failThreshold(group.failThreshold())
                .passed(passed)
                .gateMode(gateMode(group.gateMode()))
                .hardGateAction(gateAction(group.hardGateAction(), group.gateMode()))
                .operator(">=")
                .thresholdLabel(thresholdLabel(">=", group.failThreshold()))
                .actualValue(rawValue)
                .status(status(passed, gateMode(group.gateMode()), gateAction(group.hardGateAction(), group.gateMode())))
                .statusLabel(statusLabel(passed, gateMode(group.gateMode()), gateAction(group.hardGateAction(), group.gateMode())))
                .reason(reason)
                .build();
    }

    private boolean isBlockGate(HardGateResult result) {
        return isBlockingGate(result.gateMode()) && !"fail".equalsIgnoreCase(gateAction(result.hardGateAction(), result.gateMode()));
    }

    private boolean isFailGate(HardGateResult result) {
        return isBlockingGate(result.gateMode()) && "fail".equalsIgnoreCase(gateAction(result.hardGateAction(), result.gateMode()));
    }

    private boolean isBlockingGate(String gateMode) {
        return "blocking".equalsIgnoreCase(gateMode(gateMode));
    }

    private boolean isConditionalGate(String gateMode) {
        return "conditional".equalsIgnoreCase(gateMode(gateMode));
    }

    private String gateMode(String value) {
        if (value == null || value.isBlank()) {
            return "blocking";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("conditional".equals(normalized) || "warning".equals(normalized)) {
            return normalized;
        }
        return "blocking";
    }

    private String gateAction(String action, String gateMode) {
        if (action != null && !action.isBlank()) {
            String normalized = action.trim().toLowerCase(Locale.ROOT);
            if ("review".equals(normalized) || "escalate".equals(normalized) || "fail".equals(normalized) || "block".equals(normalized)) {
                return normalized;
            }
        }
        String mode = gateMode(gateMode);
        if ("conditional".equals(mode)) {
            return "review";
        }
        if ("warning".equals(mode)) {
            return "escalate";
        }
        return "block";
    }

    private String thresholdLabel(String operator, BigDecimal threshold) {
        if (threshold == null) {
            return null;
        }
        return operator + " " + threshold.stripTrailingZeros().toPlainString();
    }

    private String status(boolean passed, String gateMode, String action) {
        if (passed) {
            return "passed";
        }
        if ("block".equalsIgnoreCase(action)) {
            return "blocked";
        }
        if ("conditional".equalsIgnoreCase(gateMode)) {
            return "conditional";
        }
        if ("warning".equalsIgnoreCase(gateMode)) {
            return "warning";
        }
        return "failed";
    }

    private String statusLabel(boolean passed, String gateMode, String action) {
        if (passed) {
            return "Пройдено";
        }
        if ("block".equalsIgnoreCase(action)) {
            return "Заблокировано";
        }
        if ("conditional".equalsIgnoreCase(gateMode)) {
            return "Условно";
        }
        if ("warning".equalsIgnoreCase(gateMode)) {
            return "Предупреждение";
        }
        return "Провал";
    }

    private MetricScoreStatus resolveGroupStatus(
            ScoringGroupRule group,
            BigDecimal normalizedScore,
            MissingDataPolicy missingDataPolicy
    ) {
        if (normalizedScore == null) {
            if (missingDataPolicy == MissingDataPolicy.FAIL_METRIC
                    || (missingDataPolicy == MissingDataPolicy.BLOCK_IF_HARD_GATE && group.hardGate())) {
                return MetricScoreStatus.FAIL;
            }
            return MetricScoreStatus.NO_DATA;
        }
        if (group.failThreshold() != null && normalizedScore.compareTo(group.failThreshold()) < 0) {
            return MetricScoreStatus.FAIL;
        }
        if (group.warnThreshold() != null && normalizedScore.compareTo(group.warnThreshold()) < 0) {
            return MetricScoreStatus.WARN;
        }
        return MetricScoreStatus.PASS;
    }

    private String groupReason(
            ScoringGroupRule group,
            BigDecimal normalizedScore,
            MissingDataPolicy missingDataPolicy,
            MetricImpactMode impactMode
    ) {
        if (!impactMode.contributesToScore()) {
            return "Группа используется только для наблюдения и не влияет на итоговый балл";
        }
        if (normalizedScore == null) {
            return "Значения метрик группы не переданы; политика пропусков: " + missingDataPolicy.name().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private BigDecimal clampRatio(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value.setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String reason(
            ScoringMetricRule rule,
            BigDecimal rawValue,
            MissingDataPolicy missingDataPolicy,
            MetricImpactMode impactMode
    ) {
        if (!impactMode.contributesToScore()) {
            return "Метрика используется только для наблюдения и не влияет на итоговый балл";
        }
        if (rawValue == null) {
            return "Значение метрики не передано; политика пропусков: " + missingDataPolicy.name().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private String aggregationFor(List<ScoringMetricRule> rules, String metricCode) {
        if (rules == null || metricCode == null) {
            return null;
        }
        return rules.stream()
                .filter(rule -> metricCode.equals(rule.metricCode()))
                .map(ScoringMetricRule::aggregation)
                .findFirst()
                .orElse(null);
    }

    private record GroupDraft(
            ScoringGroupRule group,
            List<MetricScore> metricScores,
            List<HardGateResult> metricHardGateResults,
            BigDecimal rawScore,
            BigDecimal normalizedScore,
            boolean normalizationApplied
    ) {
    }
}
