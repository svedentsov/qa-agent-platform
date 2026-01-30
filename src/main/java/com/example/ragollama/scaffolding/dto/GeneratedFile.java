package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Представление одного сгенерированного файла")
public record GeneratedFile(
        String filePath,
        String content
) {
}
