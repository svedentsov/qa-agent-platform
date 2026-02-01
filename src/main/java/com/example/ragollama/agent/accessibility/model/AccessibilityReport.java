package com.example.ragollama.agent.accessibility.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Финальный отчет об аудите доступности (a11y)")
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccessibilityReport(
        @Schema(description = "Резюме и общая оценка от AI")
        String summary,

        @Schema(description = "Список приоритетных рекомендаций по исправлению")
        List<String> topRecommendations,

        @Schema(description = "Полный список технических нарушений")
        List<AccessibilityViolation> violations
) {
}
