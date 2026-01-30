package com.example.ragollama.agent.analytics.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет об оценке влияния качества кода")
public record CodeQualityImpactReport(
        List<FileQualityImpact> riskProfiles
) {
}
