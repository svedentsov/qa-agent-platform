package com.example.ragollama.agent.buganalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Структурированное представление баг-репорта")
@JsonIgnoreProperties(ignoreUnknown = true)
public record BugReportSummary(
        @Schema(description = "Краткий заголовок проблемы")
        String title,
        @Schema(description = "Пошаговая инструкция для воспроизведения")
        List<String> stepsToReproduce,
        @Schema(description = "Ожидаемое поведение системы")
        String expectedBehavior,
        @Schema(description = "Фактическое поведение системы")
        String actualBehavior
) {
}
