package com.example.ragollama.agent.performance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о прогнозируемом влиянии на производительность")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PerformanceImpactReport(
        List<FilePerformanceImpact> predictions
) {
    @Schema(description = "Прогноз влияния на производительность для одного файла")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FilePerformanceImpact(
            String filePath,
            String riskLevel,
            int predictedLatencyIncrease,
            String justification
    ) {
    }
}
