package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одна предложенная инициатива по рефакторингу")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RefactoringCandidate(
        String title,
        String problemArea,
        String justification,
        String expectedOutcome
) {
}
