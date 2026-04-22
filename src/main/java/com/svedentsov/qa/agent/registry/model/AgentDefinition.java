package com.svedentsov.qa.agent.registry.model;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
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

        @Schema(description = "Полное имя класса реализации", requiredMode = Schema.RequiredMode.REQUIRED, example = "com.svedentsov.qa.agent.git.domain.GitInspectorAgent")
        @NotBlank
        String implementationClass,

        @Schema(description = "Иерархический уровень агента (L2, L3 и т.д.)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        AgentLevel level,

        @Schema(description = "Категория агента по домену ответственности")
        AgentCategory category,

        @Schema(description = "Теги для дополнительной классификации")
        List<String> tags,

        @Schema(description = "Имя шаблона промпта в PromptService, используемое для редактирования промпта агента")
        String promptTemplateName,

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
        this(name, description, implementationClass, level, AgentCategory.ANALYTICS, List.of(), null, null, null, null);
    }
}
