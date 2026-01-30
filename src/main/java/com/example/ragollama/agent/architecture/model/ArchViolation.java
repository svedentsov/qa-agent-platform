package com.example.ragollama.agent.architecture.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного архитектурного нарушения")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ArchViolation(
        String filePath,
        String componentType,
        String violatedPrinciple,
        String description,
        String codeSnippet,
        String recommendation
) {
}
