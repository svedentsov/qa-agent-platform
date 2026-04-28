package com.svedentsov.qa.agentops.domain.scoring.model;

import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record ScoringSettings(
        boolean normalizationEnabled,
        boolean weightingEnabled,
        MissingDataPolicy missingDataPolicy,
        int roundingScale,
        BigDecimal partialImpactFactor
) {

    private static final int DEFAULT_ROUNDING_SCALE = 2;
    private static final BigDecimal DEFAULT_PARTIAL_IMPACT_FACTOR = BigDecimal.valueOf(0.5);

    public static ScoringSettings defaults() {
        return ScoringSettings.builder()
                .normalizationEnabled(true)
                .weightingEnabled(true)
                .missingDataPolicy(MissingDataPolicy.ZERO_SCORE)
                .roundingScale(DEFAULT_ROUNDING_SCALE)
                .partialImpactFactor(DEFAULT_PARTIAL_IMPACT_FACTOR)
                .build();
    }

    public int safeRoundingScale() {
        return Math.max(0, Math.min(6, roundingScale));
    }

    public MissingDataPolicy safeMissingDataPolicy() {
        return missingDataPolicy == null ? MissingDataPolicy.ZERO_SCORE : missingDataPolicy;
    }

    public BigDecimal safePartialImpactFactor() {
        if (partialImpactFactor == null) {
            return DEFAULT_PARTIAL_IMPACT_FACTOR;
        }
        if (partialImpactFactor.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (partialImpactFactor.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return partialImpactFactor;
    }
}
