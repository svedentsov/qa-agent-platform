package com.example.ragollama.agent.remediation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Предложенное исправление для фрагмента кода")
@JsonIgnoreProperties(ignoreUnknown = true)
public record CodePatch(
        String originalCodeSnippet,
        String suggestedFix,
        String justification
) {
}
