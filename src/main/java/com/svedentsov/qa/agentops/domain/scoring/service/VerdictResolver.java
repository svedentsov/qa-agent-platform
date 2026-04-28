package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class VerdictResolver {

    private final ScoreVerdictThresholds fallbackThresholds;

    public VerdictResolver(
            @Value("${agentops.scoring.default-pass-threshold:80}") BigDecimal passThreshold,
            @Value("${agentops.scoring.default-warn-threshold:60}") BigDecimal warnThreshold,
            @Value("${agentops.scoring.default-fail-threshold:40}") BigDecimal failThreshold
    ) {
        this.fallbackThresholds = new ScoreVerdictThresholds(passThreshold, warnThreshold, failThreshold);
    }

    public ScoreVerdict resolve(BigDecimal totalScore, boolean hardGateFailed, boolean hasMetricData) {
        return resolve(totalScore, hardGateFailed, hasMetricData, fallbackThresholds);
    }

    public ScoreVerdict resolve(
            BigDecimal totalScore,
            boolean hardGateFailed,
            boolean hasMetricData,
            ScoreVerdictThresholds thresholds
    ) {
        if (hardGateFailed) {
            return ScoreVerdict.BLOCKED;
        }
        if (!hasMetricData) {
            return ScoreVerdict.NO_DATA;
        }
        ScoreVerdictThresholds resolvedThresholds = thresholds == null ? fallbackThresholds : thresholds;
        if (totalScore.compareTo(valueOrFallback(resolvedThresholds.passThreshold(), fallbackThresholds.passThreshold())) >= 0) {
            return ScoreVerdict.PASS;
        }
        if (totalScore.compareTo(valueOrFallback(resolvedThresholds.warnThreshold(), fallbackThresholds.warnThreshold())) >= 0) {
            return ScoreVerdict.WARN;
        }
        if (totalScore.compareTo(valueOrFallback(resolvedThresholds.failThreshold(), fallbackThresholds.failThreshold())) >= 0) {
            return ScoreVerdict.FAIL;
        }
        return ScoreVerdict.FAIL;
    }

    private BigDecimal valueOrFallback(BigDecimal value, BigDecimal fallback) {
        return value == null ? fallback : value;
    }
}
