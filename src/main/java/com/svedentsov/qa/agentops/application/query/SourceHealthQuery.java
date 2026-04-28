package com.svedentsov.qa.agentops.application.query;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SourceHealthQuery(
        UUID sourceId,
        boolean openOnly,
        int limit,
        String environment,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        String domain,
        String riskLevel,
        boolean problemOnly
) {

    public int safeLimit() {
        return Math.min(Math.max(limit, 1), 500);
    }

    public String normalizedEnvironment() {
        return normalizeOrDefault(environment, "all");
    }

    public String normalizedDomain() {
        return normalizeOrDefault(domain, "all");
    }

    public String normalizedRiskLevel() {
        return normalizeOrDefault(riskLevel, "all");
    }

    private String normalizeOrDefault(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim().toLowerCase();
    }
}
