package com.example.ragollama.agent.analytics.model;

public record FileRiskProfile(
        String filePath,
        double coveragePercentage,
        long historicalFailureCount,
        int finalRiskScore,
        String justification
) {
}
