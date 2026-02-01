package com.example.ragollama.agent.codegeneration.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "DTO с результатом генерации кода")
public record CodeGenerationResponse(
        @Schema(description = "Сгенерированный код")
        String generatedCode,

        @Schema(description = "Язык программирования", example = "java")
        String language,

        @Schema(description = "Финальный промпт, отправленный в LLM")
        String finalPrompt
) {
}
