package com.example.ragollama.agent.git.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "DTO для запроса на анализ изменений в Git")
public record GitInspectRequest(
        @Schema(description = "Исходная Git-ссылка (хэш, ветка, тег)", requiredMode = Schema.RequiredMode.REQUIRED, example = "main")
        @NotBlank
        @Pattern(regexp = "^[\\w\\-./]+$", message = "Недопустимые символы в Git-ссылке")
        String oldRef,

        @Schema(description = "Конечная Git-ссылка (хэш, ветка, тег)", requiredMode = Schema.RequiredMode.REQUIRED, example = "feature/new-logic")
        @NotBlank
        @Pattern(regexp = "^[\\w\\-./]+$", message = "Недопустимые символы в Git-ссылке")
        String newRef
) {
}
