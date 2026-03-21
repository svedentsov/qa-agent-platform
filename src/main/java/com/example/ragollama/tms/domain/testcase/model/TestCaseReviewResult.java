package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Результат ревью тест-кейса.
 * Содержит оценку качества, проблемы и рекомендации.
 */
@Schema(description = "Результат AI-ревью тест-кейса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCaseReviewResult(
        @Schema(description = "Общая оценка качества от 0 до 100", example = "85")
        int overallScore,

        @Schema(description = "Категория качества", example = "GOOD")
        QualityCategory category,

        @Schema(description = "Краткое резюме ревью", example = "Тест-кейс хорошо структурирован, но требует уточнения шагов")
        String summary,

        @Schema(description = "Положительные аспекты")
        List<String> positives,

        @Schema(description = "Найденные проблемы")
        List<ReviewIssue> issues,

        @Schema(description = "Рекомендации по улучшению")
        List<String> suggestions,

        @Schema(description = "Проверка соответствия требованиям")
        RequirementCompliance requirementCompliance
) {
    public enum QualityCategory {
        EXCELLENT,  // 90-100
        GOOD,       // 70-89
        NEEDS_WORK, // 50-69
        POOR        // 0-49
    }

    public record ReviewIssue(
            @Schema(description = "Тип проблемы")
            IssueType type,

            @Schema(description = "Описание проблемы")
            String description,

            @Schema(description = "Серьезность")
            IssueSeverity severity,

            @Schema(description = "Конкретное место (поле)", example = "steps[2]")
            String location
    ) {
        public enum IssueType {
            UNCLEAR_STEPS,
            MISSING_PRECONDITIONS,
            VAGUE_EXPECTED_RESULT,
            MISSING_TEST_DATA,
            INCOMPLETE_COVERAGE,
            GRAMMAR_ISSUES,
            INCONSISTENT_FORMAT
        }

        public enum IssueSeverity {
            CRITICAL, HIGH, MEDIUM, LOW
        }
    }

    public record RequirementCompliance(
            @Schema(description = "Покрывает ли тест-кейс требования")
            boolean coversRequirements,

            @Schema(description = "Процент покрытия требований", example = "80")
            int coveragePercentage,

            @Schema(description = "Непокрытые аспекты требований")
            List<String> uncoveredAspects
    ) {
    }
}
