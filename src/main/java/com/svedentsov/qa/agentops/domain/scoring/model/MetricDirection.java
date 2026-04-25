package com.svedentsov.qa.agentops.domain.scoring.model;

import java.util.Locale;

public enum MetricDirection {
    HIGHER_IS_BETTER("higher_is_better"),
    LOWER_IS_BETTER("lower_is_better"),
    TARGET_RANGE("target_range"),
    BOOLEAN_PASS("boolean_pass");

    private final String code;

    MetricDirection(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static MetricDirection fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new IllegalArgumentException("Metric direction is required");
        }
        String normalized = rawCode.trim().toLowerCase(Locale.ROOT);
        for (MetricDirection direction : values()) {
            if (direction.code.equals(normalized)) {
                return direction;
            }
        }
        throw new IllegalArgumentException("Unsupported metric direction: " + rawCode);
    }
}
