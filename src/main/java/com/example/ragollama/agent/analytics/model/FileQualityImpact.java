package com.example.ragollama.agent.analytics.model;

import com.example.ragollama.shared.model.codeanalysis.CodeMetrics;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Оценка влияния качества кода для одного файла")
@JsonIgnoreProperties(ignoreUnknown = true)
public record FileQualityImpact(
        String filePath,
        CodeMetrics codeMetrics,
        long historicalFailureCount,
        int maintainabilityRisk,
        int defectProbability,
        String justification
) {
}
