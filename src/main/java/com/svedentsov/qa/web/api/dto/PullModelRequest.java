package com.svedentsov.qa.web.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "Запрос на скачивание LLM модели")
public record PullModelRequest(
        @Schema(description = "Имя модели (tag)", requiredMode = Schema.RequiredMode.REQUIRED, example = "gpt-oss:20b")
        @NotBlank(message = "Имя модели не может быть пустым")
        @Pattern(regexp = "^[a-zA-Z0-9_.-]+(:[a-zA-Z0-9_.-]+)?$", message = "Некорректный формат имени модели")
        String name
) {
}
