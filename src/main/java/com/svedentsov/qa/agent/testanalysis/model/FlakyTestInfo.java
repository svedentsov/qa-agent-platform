package com.svedentsov.qa.agent.testanalysis.model;

public record FlakyTestInfo(
        String className,
        String testName,
        long totalRuns,
        long failureCount,
        double flakinessRate
) {
}
