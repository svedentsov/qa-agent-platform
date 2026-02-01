package com.example.ragollama.agent.knowledgegraph.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Представление одного узла в графе знаний")
public record GraphNode(
        String entityId,
        String type,
        java.util.Map<String, Object> properties
) {
}
