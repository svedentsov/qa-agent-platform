package com.example.ragollama.agent.security.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Структурированное описание одного риска безопасности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthRisk(
        String riskLevel,
        String description,
        String recommendation,
        String violatesPrinciple,
        Map<String, String> relatedRule
) {
}
