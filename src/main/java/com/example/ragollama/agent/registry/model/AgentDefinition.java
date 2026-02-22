package com.example.ragollama.agent.registry.model;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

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
        AgentLevel level,

        @Schema(description = "Категория агента по домену ответственности")
        AgentCategory category,

        @Schema(description = "Теги для дополнительной классификации")
        List<String> tags,

        @Schema(description = "Требуется ли подтверждение перед выполнением")
        boolean requiresApproval,

        @Schema(description = "Время последнего запуска")
        String lastRunAt,

        @Schema(description = "Время создания")
        String createdAt,

        @Schema(description = "Время обновления")
        String updatedAt
) {
        /**
         * Конструктор для обратной совместимости без категории и тегов.
         */
        public AgentDefinition(String name, String description, String implementationClass, AgentLevel level) {
                this(name, description, implementationClass, level, AgentCategory.ANALYTICS, List.of(), false, null, null, null);
        }
}
