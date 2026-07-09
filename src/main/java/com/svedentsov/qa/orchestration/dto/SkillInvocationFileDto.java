package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * Хранит компактный набор данных Skill Invocation File DTO, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Текстовый вспомогательный файл, прикрепленный к вызову навыка.")
public record SkillInvocationFileDto(
        @Schema(description = "Относительный путь внутри пакета навыка")
        @Size(max = 512)
        String path,

        @Schema(description = "Обнаруженный или объявленный тип содержимого MIME")
        @Size(max = 120)
        String mimeType,

        @Schema(description = "Содержимое текстового файла")
        @Size(max = 50_000)
        String contentText,

        @Schema(description = "Размер файла в байтах")
        Long sizeBytes,

        @Schema(description = "SHA-256-хэш содержимого")
        @Size(max = 64)
        String sha256
) {
}
