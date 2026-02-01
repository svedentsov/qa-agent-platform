package com.example.ragollama.agent.openapi.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.HashMap;
import java.util.Map;

@Schema(description = "DTO для запроса на семантический анализ OpenAPI спецификации")
public record OpenApiQueryRequest(
        @Schema(description = "Источник OpenAPI спецификации (URL или контент)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull @Valid
        OpenApiSourceRequest source,

        @Schema(description = "Вопрос пользователя к спецификации", requiredMode = Schema.RequiredMode.REQUIRED, example = "Какие эндпоинты возвращают Pet DTO?")
        @NotBlank
        String query
) {
    public AgentContext toAgentContext() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("query", query);
        payload.put("source", source); // Передаем полиморфный объект напрямую
        return new AgentContext(payload);
    }
}
