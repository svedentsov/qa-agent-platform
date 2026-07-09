package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Хранит компактный набор данных Skill Invocation DTO, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Содержимое навыка, прикрепленное к вызову пользовательского агента.")
public record SkillInvocationDto(
        @Schema(description = "Локальный идентификатор навыка на клиенте")
        @Size(max = 120)
        String id,

        @Schema(description = "Отображаемое имя навыка")
        @Size(max = 160)
        String name,

        @Schema(description = "Краткое описание, когда использовать навык")
        @Size(max = 500)
        String description,

        @Schema(description = "Содержимое файла SKILL.md в формате Markdown")
        @Size(max = 50_000)
        String skillMd,

        @Schema(description = "Исходный адрес импорта, если навык был импортирован")
        @Size(max = 2_000)
        String sourceUrl,

        @Schema(description = "Локальный номер версии или метка")
        @Size(max = 80)
        String version,

        @Schema(description = "Сохраненный идентификатор версии навыка, если он определен сервером")
        @Size(max = 120)
        String versionId,

        @Schema(description = "SHA-256-хэш определенного SKILL.md")
        @Size(max = 128)
        String contentHash,

        @Schema(description = "Статус валидации бэкендом")
        @Size(max = 20)
        String validationStatus,

        @Schema(description = "Тип источника навыка")
        @Size(max = 20)
        String sourceType,

        @Schema(description = "Текстовые вспомогательные файлы, доступные агенту")
        @Valid
        @Size(max = 100)
        List<SkillInvocationFileDto> files
) {
    public SkillInvocationDto {
        files = immutableList(files);
    }

    public SkillInvocationDto(
            String id,
            String name,
            String description,
            String skillMd,
            String sourceUrl,
            String version
    ) {
        this(id, name, description, skillMd, sourceUrl, version, null, null, null, null, List.of());
    }

    public List<SkillInvocationFileDto> filesOrEmpty() {
        return files == null ? List.of() : files;
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
