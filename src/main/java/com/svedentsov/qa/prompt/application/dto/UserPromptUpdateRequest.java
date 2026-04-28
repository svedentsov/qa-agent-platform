package com.svedentsov.qa.prompt.application.dto;

import com.svedentsov.qa.prompt.domain.model.PromptVariable;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * DTO для обновления пользовательского промпта.
 */
public record UserPromptUpdateRequest(
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,

        @Size(max = 1000, message = "Описание не должно превышать 1000 символов")
        String description,

        UUID categoryId,

        Boolean clearCategory,

        String content,

        List<PromptVariable> variables
) {
}
