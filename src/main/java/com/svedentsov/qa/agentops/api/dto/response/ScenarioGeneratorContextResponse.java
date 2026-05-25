package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioGeneratorContextResponse(
        AgentContextDto selectedAgent,
        GoalContextDto testingGoal,
        DomainContextDto domain,
        KnowledgeContextDto knowledgeSources,
        DefectContextDto defectHistory,
        RunContextDto recentRuns,
        RiskContextDto risks,
        OffsetDateTime generatedAt
) {

    @Builder
    public record AgentContextDto(
            String id,
            String name,
            String version,
            String level,
            String description,
            List<String> tags
    ) {
    }

    @Builder
    public record GoalContextDto(
            String title,
            String description,
            boolean editable
    ) {
    }

    @Builder
    public record DomainContextDto(
            String code,
            String name,
            List<String> channels,
            List<String> segments
    ) {
    }

    @Builder
    public record KnowledgeContextDto(
            int totalSources,
            int activeSources,
            List<UUID> selectedSourceIds,
            List<String> sourceNames,
            String status
    ) {
    }

    @Builder
    public record DefectContextDto(
            int openCount,
            int criticalCount,
            String periodLabel
    ) {
    }

    @Builder
    public record RunContextDto(
            int totalRuns,
            BigDecimal successRate,
            List<BigDecimal> trend
    ) {
    }

    @Builder
    public record RiskContextDto(
            int highCount,
            int mediumCount,
            String summary
    ) {
    }
}
