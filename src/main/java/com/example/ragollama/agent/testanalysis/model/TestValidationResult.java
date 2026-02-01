package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Структурированный результат анализа качества автотеста")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestValidationResult(
        int overallScore,
        String summary,
        List<String> positives,
        List<String> suggestions
) {
}
