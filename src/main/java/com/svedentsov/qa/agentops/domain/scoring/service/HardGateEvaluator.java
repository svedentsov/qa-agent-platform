package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class HardGateEvaluator {

    private final MetricThresholdEvaluator thresholdEvaluator;

    public HardGateEvaluator(MetricThresholdEvaluator thresholdEvaluator) {
        this.thresholdEvaluator = thresholdEvaluator;
    }

    public HardGateResult evaluate(ScoringMetricRule rule, BigDecimal rawValue) {
        if (!rule.hardGate()) {
            throw new IllegalArgumentException("Cannot evaluate non-hard-gate metric as a hard gate");
        }

        if (rawValue == null) {
            return build(rule, null, false, "No data for hard gate metric");
        }

        boolean passed = !thresholdEvaluator.isFailing(rule, rawValue);
        return build(rule, rawValue, passed, passed ? "Hard gate passed" : "Hard gate threshold failed");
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
                .reason(reason)
                .build();
    }
}
