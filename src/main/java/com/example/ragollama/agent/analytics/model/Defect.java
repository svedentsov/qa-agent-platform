package com.example.ragollama.agent.analytics.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Представление одного дефекта в кластере")
public record Defect(
        String documentId,
        String sourceName,
        String content
) {
}
