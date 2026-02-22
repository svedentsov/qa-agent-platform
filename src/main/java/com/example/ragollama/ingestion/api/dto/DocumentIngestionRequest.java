package com.example.ragollama.ingestion.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "DTO для загрузки нового документа для RAG с контролем доступа и версионированием")
public record DocumentIngestionRequest(
        @Schema(description = "Имя источника документа", requiredMode = Schema.RequiredMode.REQUIRED, example = "JIRA-123.txt")
        @NotBlank(message = "Имя источника не может быть пустым")
        @Size(max = 255, message = "Имя источника не должно превышать 255 символов")
        String sourceName,

        @Schema(description = "Полный текст документа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Текст документа не может быть пустым")
        @Size(max = 10_000_000, message = "Текст документа слишком большой (макс 10МБ)")
        String text,

        @Schema(description = "Опциональная карта с метаданными для фильтрации", example = "{\"doc_type\": \"test_case\", \"priority\": \"High\"}")
        Map<String, Object> metadata,

        @Schema(description = "Является ли документ общедоступным", defaultValue = "false")
        boolean isPublic,

        @Schema(description = "Список ролей, имеющих доступ к документу", example = "[\"ROLE_ADMIN\", \"ROLE_DEV\"]")
        List<String> allowedRoles,

        @Schema(description = "Метаданные о версии источника", example = "{\"commit_sha\": \"a1b2c3d4\", \"modified_at\": \"2024-08-15T10:00:00Z\"}")
        Map<String, Object> versionMetadata,

        @Schema(description = "ID коллекции базы знаний для автоматической привязки документа", example = "550e8400-e29b-41d4-a716-446655440000")
        UUID targetCollectionId
) {
}
