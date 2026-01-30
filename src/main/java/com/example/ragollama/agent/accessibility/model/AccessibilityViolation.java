package com.example.ragollama.agent.accessibility.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Одно техническое нарушение доступности (a11y)")
public record AccessibilityViolation(
        String id,
        String severity,
        String description,
        String helpUrl,
        List<String> nodes
) {
}
