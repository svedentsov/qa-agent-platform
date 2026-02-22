package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Запрос на расширенную генерацию тест-кейсов с AI-ревью.
 */
@Schema(description = "Запрос на расширенную генерацию тест-кейсов с ревью и проверкой дубликатов")
public record EnhancedTestCaseGenerationRequest(
        @Schema(description = "Текстовое описание требований", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Требования не могут быть пустыми")
        String requirements,

        @Schema(description = "ID проекта для проверки дубликатов", example = "550e8400-e29b-41d4-a716-446655440000")
        String projectId,

        @Schema(description = "Типы тестов для генерации", example = "[\"POSITIVE\", \"NEGATIVE\", \"EDGE_CASE\"]")
        @NotNull
        @Size(min = 1, max = 3, message = "Должен быть указан хотя бы один тип теста")
        List<String> testTypes,

        @Schema(description = "Количество тест-кейсов для генерации", example = "5")
        int count,

        @Schema(description = "Дополнительный контекст для генерации")
        String additionalContext
) {
    public EnhancedTestCaseGenerationRequest {
        if (testTypes == null) {
            testTypes = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
        }
        if (count <= 0) {
            count = 5;
        }
    }

    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "requirementsText", requirements,
                "projectId", projectId != null ? projectId : "",
                "testTypes", testTypes,
                "count", count,
                "additionalContext", additionalContext != null ? additionalContext : ""
        ));
    }
}
