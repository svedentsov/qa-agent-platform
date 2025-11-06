package com.example.ragollama.scaffolding.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO для унифицированного представления одного сгенерированного файла.
 *
 * @param filePath Относительный путь для сохранения файла.
 * @param content  Содержимое файла.
 */
@Schema(description = "Представление одного сгенерированного файла")
public record GeneratedFile(
        String filePath,
        String content
) {
}
