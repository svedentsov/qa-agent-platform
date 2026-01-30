package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного фактора риска")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RiskFactor(
        String area,
        String severity,
        String description
) {
}
