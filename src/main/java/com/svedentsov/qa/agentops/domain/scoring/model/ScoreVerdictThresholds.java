package com.svedentsov.qa.agentops.domain.scoring.model;

import java.math.BigDecimal;

public record ScoreVerdictThresholds(
        BigDecimal passThreshold,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        BigDecimal targetThreshold,
        BigDecimal excellentThreshold
) {
    public ScoreVerdictThresholds(
            BigDecimal passThreshold,
            BigDecimal warnThreshold,
            BigDecimal failThreshold
    ) {
        this(passThreshold, warnThreshold, failThreshold, passThreshold, passThreshold);
    }
}
