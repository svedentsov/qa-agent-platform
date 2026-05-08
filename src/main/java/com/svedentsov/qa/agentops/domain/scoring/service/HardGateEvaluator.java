package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;

@Service
public class HardGateEvaluator {

    private final MetricThresholdEvaluator thresholdEvaluator;

    public HardGateEvaluator(MetricThresholdEvaluator thresholdEvaluator) {
        this.thresholdEvaluator = thresholdEvaluator;
    }

    public HardGateResult evaluate(ScoringMetricRule rule, BigDecimal rawValue) {
        if (!rule.hardGate()) {
            throw new IllegalArgumentException("Метрика без признака жесткого порога не может оцениваться как жесткий порог");
        }

        if (rawValue == null) {
            return build(rule, null, false, "Нет данных для метрики жесткого порога");
        }

        boolean passed = !thresholdEvaluator.isFailing(rule, rawValue);
        return build(rule, rawValue, passed, passed ? "Жесткий порог пройден" : "Жесткий порог не выполнен");
    }

    private HardGateResult build(ScoringMetricRule rule, BigDecimal rawValue, boolean passed, String reason) {
        return HardGateResult.builder()
                .metricId(rule.metricId())
                .metricCode(rule.metricCode())
                .metricName(rule.metricName())
                .groupId(rule.groupId())
                .groupCode(rule.groupCode())
                .groupName(rule.groupName())
                .scope("metric")
                .rawValue(rawValue)
                .failThreshold(rule.failThreshold())
                .passed(passed)
                .gateMode(gateMode(rule.gateMode()))
                .operator(operator(rule.direction()))
                .thresholdLabel(thresholdLabel(operator(rule.direction()), rule.failThreshold()))
                .actualValue(rawValue)
                .status(status(passed, gateMode(rule.gateMode())))
                .statusLabel(statusLabel(passed, gateMode(rule.gateMode())))
                .reason(reason)
                .build();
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

    private String operator(MetricDirection direction) {
        if (direction == null) {
            return "";
        }
        return switch (direction) {
            case HIGHER_IS_BETTER, TARGET_RANGE -> ">=";
            case LOWER_IS_BETTER -> "<=";
            case BOOLEAN_PASS -> "=";
        };
    }

    private String thresholdLabel(String operator, BigDecimal threshold) {
        if (threshold == null) {
            return null;
        }
        return (operator == null || operator.isBlank() ? "" : operator + " ") + threshold.stripTrailingZeros().toPlainString();
    }

    private String status(boolean passed, String gateMode) {
        if (passed) {
            return "passed";
        }
        if ("conditional".equalsIgnoreCase(gateMode)) {
            return "conditional";
        }
        if ("warning".equalsIgnoreCase(gateMode)) {
            return "warning";
        }
        return "failed";
    }

    private String statusLabel(boolean passed, String gateMode) {
        if (passed) {
            return "Пройдено";
        }
        if ("conditional".equalsIgnoreCase(gateMode)) {
            return "Условно";
        }
        if ("warning".equalsIgnoreCase(gateMode)) {
            return "Предупреждение";
        }
        return "Не пройдено";
    }
}
