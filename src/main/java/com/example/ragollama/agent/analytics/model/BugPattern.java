package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Описание одного обнаруженного паттерна багов")
@JsonIgnoreProperties(ignoreUnknown = true)
public record BugPattern(
        String patternTitle,
        String description,
        String severity,
        String recommendation,
        List<String> exampleBugIds
) {
}
