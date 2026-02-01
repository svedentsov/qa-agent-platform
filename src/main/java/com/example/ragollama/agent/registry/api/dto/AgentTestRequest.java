package com.example.ragollama.agent.registry.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

@Schema(description = "DTO для запуска тестирования агента")
public record AgentTestRequest(
        @Schema(description = "Карта аргументов контекста для выполнения агента", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        Map<String, Object> arguments
) {
}
