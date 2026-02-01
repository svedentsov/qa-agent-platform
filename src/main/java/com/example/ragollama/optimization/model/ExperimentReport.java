package com.example.ragollama.optimization.model;

import com.example.ragollama.evaluation.model.EvaluationResult;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Финальный отчет о результатах эксперимента")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExperimentReport(
        @Schema(description = "Имя варианта-победителя (или 'baseline', если никто не лучше)")
        String winningVariant,

        @Schema(description = "Резюме для принятия решений от AI-аналитика")
        String executiveSummary,

        @Schema(description = "Карта с полными результатами оценки для каждого варианта, включая baseline")
        Map<String, EvaluationResult> results
) {
}
