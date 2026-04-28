package com.svedentsov.qa.agentops.domain.scoring.model;

import java.math.BigDecimal;

public record ScoreVerdictThresholds(
        BigDecimal passThreshold,
        BigDecimal warnThreshold,
        BigDecimal failThreshold
) {
}
