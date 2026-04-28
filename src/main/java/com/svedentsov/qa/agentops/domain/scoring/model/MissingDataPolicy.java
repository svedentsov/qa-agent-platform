package com.svedentsov.qa.agentops.domain.scoring.model;

import java.util.Locale;

public enum MissingDataPolicy {
    ZERO_SCORE,
    EXCLUDE_AND_REWEIGHT,
    FAIL_METRIC,
    BLOCK_IF_HARD_GATE;

    public static MissingDataPolicy fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return ZERO_SCORE;
        }
        String normalized = rawCode.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_');
        for (MissingDataPolicy policy : values()) {
            if (policy.name().equals(normalized)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("Unsupported missing data policy: " + rawCode);
    }

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
