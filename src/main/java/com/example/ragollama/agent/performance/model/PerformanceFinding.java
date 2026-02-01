package com.example.ragollama.agent.performance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одной найденной проблемы производительности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PerformanceFinding(
        String filePath,
        String lines,
        String antiPatternType,
        String severity,
        String explanation,
        String suggestedFix
) {
}
