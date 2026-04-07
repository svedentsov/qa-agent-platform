package com.svedentsov.rag.prompt.application.dto;

import com.svedentsov.rag.prompt.domain.model.PromptVariable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * DTO для создания пользовательского промпта.
 */
public record UserPromptCreateRequest(
        @NotBlank(message = "Название промпта обязательно")
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,

        @Size(max = 1000, message = "Описание не должно превышать 1000 символов")
        String description,

        UUID categoryId,

        @NotBlank(message = "Содержимое промпта обязательно")
        String content,

        List<PromptVariable> variables
) {
}