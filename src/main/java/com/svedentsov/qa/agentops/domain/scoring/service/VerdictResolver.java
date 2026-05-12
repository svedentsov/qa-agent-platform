package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class VerdictResolver {

    private final ScoreVerdictThresholds defaultThresholds;

    public VerdictResolver(
            @Value("${agentops.scoring.default-pass-threshold}") BigDecimal passThreshold,
            @Value("${agentops.scoring.default-warn-threshold}") BigDecimal warnThreshold,
            @Value("${agentops.scoring.default-fail-threshold}") BigDecimal failThreshold
    ) {
        this.defaultThresholds = new ScoreVerdictThresholds(passThreshold, warnThreshold, failThreshold);
    }

    public ScoreVerdict resolve(BigDecimal totalScore, boolean hardGateFailed, boolean hasMetricData) {
        return resolve(totalScore, hardGateFailed, hasMetricData, defaultThresholds);
    }

    public ScoreVerdict resolve(
            BigDecimal totalScore,
            boolean hardGateFailed,
            boolean conditionalGateFailed,
            boolean hasMetricData,
            ScoreVerdictThresholds thresholds
    ) {
        return resolve(totalScore, hardGateFailed, false, conditionalGateFailed, hasMetricData, thresholds);
    }

    public ScoreVerdict resolve(
            BigDecimal totalScore,
            boolean hardGateFailed,
            boolean failGateFailed,
            boolean conditionalGateFailed,
            boolean hasMetricData,
            ScoreVerdictThresholds thresholds
    ) {
        if (hardGateFailed) {
            return ScoreVerdict.BLOCKED;
        }
        if (failGateFailed) {
            return ScoreVerdict.FAIL;
        }
        if (!hasMetricData) {
            return ScoreVerdict.NO_DATA;
        }
        ScoreVerdictThresholds resolvedThresholds = thresholds == null ? defaultThresholds : thresholds;
        if (totalScore.compareTo(valueOrDefault(resolvedThresholds.passThreshold(), defaultThresholds.passThreshold())) >= 0) {
            return conditionalGateFailed ? ScoreVerdict.CONDITIONAL_PASS : ScoreVerdict.PASS;
        }
        if (totalScore.compareTo(valueOrDefault(resolvedThresholds.warnThreshold(), defaultThresholds.warnThreshold())) >= 0) {
            return conditionalGateFailed ? ScoreVerdict.CONDITIONAL_PASS : ScoreVerdict.WARN;
        }
        if (totalScore.compareTo(valueOrDefault(resolvedThresholds.failThreshold(), defaultThresholds.failThreshold())) >= 0) {
            return ScoreVerdict.FAIL;
        }
        return ScoreVerdict.FAIL;
    }

    public ScoreVerdict resolve(
            BigDecimal totalScore,
            boolean hardGateFailed,
            boolean hasMetricData,
            ScoreVerdictThresholds thresholds
    ) {
        return resolve(totalScore, hardGateFailed, false, hasMetricData, thresholds);
    }

    private BigDecimal valueOrDefault(BigDecimal value, BigDecimal defaultValue) {
        return value == null ? defaultValue : value;
    }
}
