package com.example.ragollama.agent.ux.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного нарушения эвристики юзабилити")
@JsonIgnoreProperties(ignoreUnknown = true)
public record HeuristicViolation(
        String heuristicViolated,
        String severity,
        String description,
        String violatingElementSnippet,
        String recommendation
) {
}
