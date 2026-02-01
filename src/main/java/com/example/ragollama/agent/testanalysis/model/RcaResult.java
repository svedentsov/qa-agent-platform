package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Структурированный результат анализа первопричины")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RcaResult(
        String mostLikelyCause,
        double confidenceScore,
        String reasoning,
        String culpritFile,
        String recommendation
) {
}
