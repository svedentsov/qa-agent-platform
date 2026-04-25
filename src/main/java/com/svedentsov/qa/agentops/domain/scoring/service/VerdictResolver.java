package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class VerdictResolver {

    private static final BigDecimal PASS_THRESHOLD = BigDecimal.valueOf(80);
    private static final BigDecimal WARN_THRESHOLD = BigDecimal.valueOf(60);
    private static final BigDecimal FAIL_THRESHOLD = BigDecimal.valueOf(40);

    public ScoreVerdict resolve(BigDecimal totalScore, boolean hardGateFailed, boolean hasMetricData) {
        if (hardGateFailed) {
            return ScoreVerdict.BLOCKED;
        }
        if (!hasMetricData) {
            return ScoreVerdict.NO_DATA;
        }
        if (totalScore.compareTo(PASS_THRESHOLD) >= 0) {
            return ScoreVerdict.PASS;
        }
        if (totalScore.compareTo(WARN_THRESHOLD) >= 0) {
            return ScoreVerdict.WARN;
        }
        if (totalScore.compareTo(FAIL_THRESHOLD) >= 0) {
            return ScoreVerdict.FAIL;
        }
        return ScoreVerdict.FAIL;
    }
}
