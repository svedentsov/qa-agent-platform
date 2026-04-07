package com.svedentsov.rag.prompt.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * DTO для создания/обновления категории промптов.
 */
public record PromptCategoryRequest(
        @NotBlank(message = "Название категории обязательно")
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,

        @Size(max = 1000, message = "Описание не должно превышать 1000 символов")
        String description,

        @Size(max = 50, message = "Иконка не должна превышать 50 символов")
        String icon,

        @Size(max = 20, message = "Цвет не должен превышать 20 символов")
        String color,

        Integer sortOrder
) {
}