package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Результат приоритизации тест-кейса.
 */
@Schema(description = "Результат приоритизации тест-кейса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCasePriorityResult(
        @Schema(description = "ID тест-кейса")
        String testCaseId,

        @Schema(description = "Рекомендуемый приоритет", example = "HIGH")
        String recommendedPriority,

        @Schema(description = "Текущий приоритет", example = "MEDIUM")
        String currentPriority,

        @Schema(description = "Оценка критичности (0-100)", example = "85")
        int criticalityScore,

        @Schema(description = "Оценка частоты использования (0-100)", example = "70")
        int usageFrequencyScore,

        @Schema(description = "Оценка риска (0-100)", example = "90")
        int riskScore,

        @Schema(description = "Обоснование приоритета")
        String reasoning,

        @Schema(description = "Факторы, влияющие на приоритет")
        List<PriorityFactor> factors
) {
    public record PriorityFactor(
            @Schema(description = "Название фактора")
            String name,

            @Schema(description = "Влияние фактора", example = "POSITIVE")
            FactorImpact impact,

            @Schema(description = "Вес фактора (0-100)")
            int weight,

            @Schema(description = "Описание")
            String description
    ) {
        public enum FactorImpact {
            POSITIVE, NEGATIVE, NEUTRAL
        }
    }
}
