package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Финальный отчет об оценке готовности релиза")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReleaseReadinessReport(
        String readinessDecision,
        int confidenceScore,
        String executiveSummary,
        List<RiskFactor> riskFactors,
        List<String> recommendations
) {
}
