package com.example.ragollama.tms.domain.integration.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Результат AI-анализа связи между тестом и требованием.
 */
@Schema(description = "Результат AI-анализа связи между тестом и требованием")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TraceabilityAnalysisResult(
        String testName,
        String coveredRequirement,
        String explanation
) {
}
