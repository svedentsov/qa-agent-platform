package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class MetricThresholdEvaluator {

    public boolean isFailing(ScoringMetricRule rule, BigDecimal rawValue) {
        if (rawValue == null) {
            return true;
        }
        if (rule.failThreshold() == null) {
            return false;
        }
        return crossesThreshold(rawValue, rule.failThreshold(), rule.direction());
    }

    public boolean isWarning(ScoringMetricRule rule, BigDecimal rawValue) {
        if (rawValue == null || rule.warnThreshold() == null) {
            return false;
        }
        return crossesThreshold(rawValue, rule.warnThreshold(), rule.direction());
    }

    private boolean crossesThreshold(BigDecimal rawValue, BigDecimal threshold, MetricDirection direction) {
        return switch (direction) {
            case HIGHER_IS_BETTER -> rawValue.compareTo(threshold) < 0;
            case LOWER_IS_BETTER -> rawValue.compareTo(threshold) > 0;
            case BOOLEAN_PASS -> rawValue.compareTo(BigDecimal.ZERO) <= 0;
            case TARGET_RANGE -> rawValue.compareTo(threshold) < 0;
        };
    }
}
