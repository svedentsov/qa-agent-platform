package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Один пункт в иерархическом чек-листе с контекстом")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChecklistItem(
        String checkItem,
        String context
) {
}
