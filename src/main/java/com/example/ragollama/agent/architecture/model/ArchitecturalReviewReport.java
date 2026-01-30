package com.example.ragollama.agent.architecture.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Агрегированный отчет об архитектурном ревью")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ArchitecturalReviewReport(
        int overallHealthScore,
        String executiveSummary,
        String markdownReport
) {
}
