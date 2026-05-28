package com.svedentsov.qa.aiagenttesting.api.dto.response;

import java.time.OffsetDateTime;
import java.util.List;

public final class AiAgentTestingOverviewDtos {

    private AiAgentTestingOverviewDtos() {
    }

    public record OverviewDto(
            List<AgentSummaryDto> agents,
            List<RunSummaryDto> recentRuns,
            AnalyticsSummaryDto analytics,
            List<TrendPointDto> successTrend,
            OffsetDateTime generatedAt
    ) {
    }

    public record AgentSummaryDto(
            String name,
            String title,
            String description,
            String level,
            String category,
            String categoryLabel,
            String status,
            OffsetDateTime latestRunAt,
            long runCount,
            Double successRate
    ) {
    }

    public record RunSummaryDto(
            String id,
            String agentName,
            String title,
            String status,
            String verdict,
            Long durationMs,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String source
    ) {
    }

    public record AnalyticsSummaryDto(
            long agentsCount,
            long totalRuns,
            long passedRuns,
            long failedRuns,
            long runningRuns,
            long testbenchRuns,
            double successRate,
            double successRateDelta,
            double avgResponseTimeSeconds,
            double avgResponseTimeDeltaSeconds
    ) {
    }

    public record TrendPointDto(
            String label,
            double value
    ) {
    }
}
