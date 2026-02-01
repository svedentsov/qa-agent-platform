package com.example.ragollama.agent.strategy.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Сводный отчет с аналитикой по всем проектам")
public record FederatedReport(
        String strategicSummary,
        List<ProjectHealthSummary> projectHealthScores
) {
}
