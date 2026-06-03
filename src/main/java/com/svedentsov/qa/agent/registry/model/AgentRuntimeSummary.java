package com.svedentsov.qa.agent.registry.model;

public record AgentRuntimeSummary(
        long totalRuns,
        long successCount,
        long failureCount,
        double successRate,
        double averageDurationMs,
        Long totalTokens,
        Double totalCostUsd,
        String lastStatus,
        String lastRunAt
) {
    public static AgentRuntimeSummary empty() {
        return new AgentRuntimeSummary(0, 0, 0, 0.0, 0.0, 0L, 0.0, null, null);
    }
}
