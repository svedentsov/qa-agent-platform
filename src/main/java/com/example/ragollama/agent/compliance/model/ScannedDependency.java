package com.example.ragollama.agent.compliance.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одна просканированная зависимость")
public record ScannedDependency(
        String group,
        String name,
        String version,
        String license
) {
}
