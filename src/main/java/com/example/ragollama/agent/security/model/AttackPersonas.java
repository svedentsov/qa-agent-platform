package com.example.ragollama.agent.security.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Набор персон для симуляции атаки на RBAC")
@JsonIgnoreProperties(ignoreUnknown = true)
public record AttackPersonas(
        @Schema(description = "Описание сценария атаки")
        String attackScenario,
        @Schema(description = "Список персон")
        List<Persona> personas
) {
    @Schema(description = "Одна персона для тестирования")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Persona(String role, String tenantId, String description) {
    }
}
