package com.example.ragollama.agent.registry.model;

import com.example.ragollama.agent.AgentLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Описание агента-инструмента для динамической регистрации")
public record AgentDefinition(
        @Schema(description = "Уникальное имя агента", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String name,

        @Schema(description = "Описание для LLM-планировщика", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String description,

        @Schema(description = "Полное имя класса реализации", requiredMode = Schema.RequiredMode.REQUIRED, example = "com.example.ragollama.agent.git.domain.GitInspectorAgent")
        @NotBlank
        String implementationClass,

        @Schema(description = "Иерархический уровень агента (L2, L3 и т.д.)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        AgentLevel level
) {
}
