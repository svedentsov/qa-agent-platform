package com.svedentsov.qa.agentops.domain.scoring.model;

import java.util.Locale;

public enum MetricImpactMode {
    FULL,
    PARTIAL,
    OBSERVABILITY_ONLY;

    public static MetricImpactMode fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return FULL;
        }
        String normalized = rawCode.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_');
        for (MetricImpactMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unsupported metric impact mode: " + rawCode);
    }

    public boolean contributesToScore() {
        return this != OBSERVABILITY_ONLY;
    }
}
