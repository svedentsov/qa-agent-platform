package com.example.ragollama.agent.metrics.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "DTO для отправки результатов тестового прогона из CI/CD")
public record TestMetricsCollectionRequest(
        @Schema(description = "Уникальный ID проекта, из которого пришли метрики", requiredMode = Schema.RequiredMode.REQUIRED, example = "phoenix-backend")
        @NotBlank
        String projectId,

        @Schema(description = "Содержимое JUnit XML отчета в виде строки", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String junitXmlContent,

        @Schema(description = "SHA-хэш коммита", requiredMode = Schema.RequiredMode.REQUIRED, example = "a1b2c3d4e5f6")
        @NotBlank @Size(max = 40)
        String commitHash,

        @Schema(description = "Имя ветки", example = "feature/new-logic")
        @Size(max = 255)
        String branchName
) {
}
