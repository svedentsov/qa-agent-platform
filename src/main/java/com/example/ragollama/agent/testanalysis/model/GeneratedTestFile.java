package com.example.ragollama.agent.testanalysis.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Сгенерированный тестовый файл")
public record GeneratedTestFile(
        String fileName,
        String content
) {
}
