package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScoringEngine {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final MetricNormalizationService normalizationService;
    private final HardGateEvaluator hardGateEvaluator;
    private final MetricThresholdEvaluator thresholdEvaluator;
    private final VerdictResolver verdictResolver;

    public ScoringResult calculate(UUID modelVersionId, List<ScoringMetricRule> rules, Map<String, BigDecimal> metricValues) {
        if (rules == null || rules.isEmpty()) {
            throw new IllegalArgumentException("Evaluation model version has no included metric rules");
        }
        if (metricValues == null) {
            throw new IllegalArgumentException("Metric values are required");
        }

        List<MetricScore> metricScores = new ArrayList<>();
        List<HardGateResult> hardGateResults = new ArrayList<>();
        BigDecimal totalScore = BigDecimal.ZERO;

        for (ScoringMetricRule rule : rules.stream().sorted(Comparator.comparingInt(ScoringMetricRule::sortOrder)).toList()) {
            BigDecimal rawValue = metricValues.get(rule.metricCode());
            BigDecimal normalizedScore = normalizationService.normalize(
                    rawValue,
                    rule.minValue(),
                    rule.targetValue(),
                    rule.failThreshold(),
                    rule.direction()
            );
            BigDecimal contribution = normalizedScore == null
                    ? BigDecimal.ZERO
                    : normalizedScore.multiply(rule.weightPercent()).setScale(4, RoundingMode.HALF_UP);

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
                    .contribution(contribution)
                    .status(resolveMetricStatus(rule, rawValue))
                    .hardGate(rule.hardGate())
                    .reason(rawValue == null ? "No metric value supplied" : null)
                    .build());
        }

        boolean hardGateFailed = hardGateResults.stream().anyMatch(result -> !result.passed());
        boolean hasMetricData = metricScores.stream().anyMatch(score -> score.rawValue() != null);

        return ScoringResult.builder()
                .modelVersionId(modelVersionId)
                .totalScore(totalScore.min(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .verdict(verdictResolver.resolve(totalScore, hardGateFailed, hasMetricData))
                .metricScores(List.copyOf(metricScores))
                .hardGateResults(List.copyOf(hardGateResults))
                .build();
    }

    private MetricScoreStatus resolveMetricStatus(ScoringMetricRule rule, BigDecimal rawValue) {
        if (rawValue == null) {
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
}
