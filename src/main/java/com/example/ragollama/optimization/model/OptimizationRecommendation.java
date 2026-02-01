package com.example.ragollama.optimization.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одна рекомендация по оптимизации")
@JsonIgnoreProperties(ignoreUnknown = true)
public record OptimizationRecommendation(
        String parameterPath,
        String currentValue,
        String suggestedValue,
        String justification,
        String expectedImpact
) {
}
