package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scoring.model.GroupScore;
import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class FormulaScoringService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final int SCORE_SCALE = 4;

    private final MetricFormulaEvaluator formulaEvaluator;
    private final VerdictResolver verdictResolver;

    @Value("${agentops.scoring.default-formula}")
    private String defaultScoringFormula;

    public ScoringResult applyFormula(
            ScoringResult baseResult,
            String formula,
            ScoreVerdictThresholds thresholds
    ) {
        if (baseResult == null || !isCustomFormula(formula)) {
            return baseResult;
        }
        Map<String, BigDecimal> variables = variables(baseResult);
        BigDecimal formulaScore = formulaEvaluator.evaluate(formula, variables);
        if (formulaScore == null) {
            throw new IllegalArgumentException(
                    "Формула скоринга не может быть вычислена по доступным метрикам и группам: " + formula
            );
        }
        BigDecimal totalScore = clampScore(formulaScore);
        return ScoringResult.builder()
                .modelVersionId(baseResult.modelVersionId())
                .totalScore(totalScore)
                .verdict(verdictResolver.resolve(
                        totalScore,
                        hardGateFailed(baseResult.hardGateResults()),
                        failGateFailed(baseResult.hardGateResults()),
                        conditionalGateFailed(baseResult.hardGateResults()),
                        hasMetricData(baseResult.metricScores()),
                        thresholds
                ))
                .groupScores(baseResult.groupScores())
                .metricScores(baseResult.metricScores())
                .hardGateResults(baseResult.hardGateResults())
                .build();
    }

    private boolean isCustomFormula(String formula) {
        if (formula == null || formula.isBlank()) {
            return false;
        }
        String normalized = formula.trim();
        return defaultScoringFormula == null || !defaultScoringFormula.equalsIgnoreCase(normalized);
    }

    private Map<String, BigDecimal> variables(ScoringResult result) {
        Map<String, BigDecimal> variables = new LinkedHashMap<>();
        putAliases(variables, "weighted_sum", result.totalScore());
        putAliases(variables, "weighted_score", result.totalScore());
        putAliases(variables, "base_score", result.totalScore());
        putAliases(variables, "total_score", result.totalScore());

        List<GroupScore> groups = result.groupScores() == null ? List.of() : result.groupScores();
        for (GroupScore group : groups) {
            putScoreVariables(variables, group.groupCode(), group.normalizedScore(), group.rawValue(), group.contribution(), group.weightPercent());
        }

        List<MetricScore> metrics = result.metricScores() == null ? List.of() : result.metricScores();
        for (MetricScore metric : metrics) {
            putScoreVariables(variables, metric.metricCode(), metric.normalizedScore(), metric.rawValue(), metric.contribution(), metric.weightPercent());
        }

        List<HardGateResult> gates = result.hardGateResults() == null ? List.of() : result.hardGateResults();
        long failed = gates.stream().filter(gate -> !gate.passed()).count();
        long passed = gates.stream().filter(HardGateResult::passed).count();
        putAliases(variables, "hard_gates_total", BigDecimal.valueOf(gates.size()));
        putAliases(variables, "hard_gates_failed", BigDecimal.valueOf(failed));
        putAliases(variables, "hard_gate_failures", BigDecimal.valueOf(failed));
        putAliases(variables, "hard_gates_passed", BigDecimal.valueOf(passed));
        return variables;
    }

    private void putScoreVariables(
            Map<String, BigDecimal> variables,
            String code,
            BigDecimal normalizedScore,
            BigDecimal rawValue,
            BigDecimal contribution,
            BigDecimal weightPercent
    ) {
        String key = variableKey(code);
        if (key == null) {
            return;
        }
        BigDecimal primary = firstNonNull(normalizedScore, rawValue, contribution);
        putAliases(variables, key, primary);
        putAliases(variables, key + "_raw", rawValue);
        putAliases(variables, key + "_raw_value", rawValue);
        putAliases(variables, key + "_normalized", normalizedScore);
        putAliases(variables, key + "_normalized_score", normalizedScore);
        putAliases(variables, key + "_contribution", contribution);
        putAliases(variables, key + "_weight", weightPercent);
        putAliases(variables, key + "_weight_percent", weightPercent);
    }

    private String variableKey(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return code.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private void putAliases(Map<String, BigDecimal> variables, String key, BigDecimal value) {
        if (key == null || key.isBlank() || value == null) {
            return;
        }
        variables.put(key, value);
        variables.put(key.toLowerCase(Locale.ROOT), value);
    }

    private BigDecimal firstNonNull(BigDecimal... values) {
        if (values == null) {
            return null;
        }
        for (BigDecimal value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private BigDecimal clampScore(BigDecimal score) {
        return score.max(ZERO).min(ONE_HUNDRED).setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private boolean hardGateFailed(List<HardGateResult> gates) {
        return (gates == null ? List.<HardGateResult>of() : gates).stream()
                .anyMatch(result -> !result.passed() && isBlockGate(result));
    }

    private boolean failGateFailed(List<HardGateResult> gates) {
        return (gates == null ? List.<HardGateResult>of() : gates).stream()
                .anyMatch(result -> !result.passed() && isFailGate(result));
    }

    private boolean conditionalGateFailed(List<HardGateResult> gates) {
        return (gates == null ? List.<HardGateResult>of() : gates).stream()
                .anyMatch(result -> !result.passed() && isConditionalGate(result.gateMode()));
    }

    private boolean hasMetricData(List<MetricScore> metrics) {
        return metrics != null && metrics.stream().anyMatch(score -> score.rawValue() != null);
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
}
