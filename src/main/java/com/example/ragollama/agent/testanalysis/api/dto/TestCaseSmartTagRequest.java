package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на умное тегирование тест-кейса.
 */
@Schema(description = "Запрос на умное тегирование тест-кейса")
public record TestCaseSmartTagRequest(
        @Schema(description = "Тест-кейс для тегирования", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TestCaseData testCase,

        @Schema(description = "Существующие теги в системе")
        List<String> existingTags,

        @Schema(description = "Контекст проекта для контекстного тегирования")
        String projectContext
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "testCase", testCase != null ? testCase.toMap() : Map.of(),
                "existingTags", existingTags != null ? existingTags : List.of(),
                "projectContext", projectContext != null ? projectContext : ""
        ));
    }

    @Schema(description = "Данные тест-кейса")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String type,
            List<String> steps,
            String expectedResult,
            List<String> tags
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "id", id != null ? id : "",
                    "title", title != null ? title : "",
                    "description", description != null ? description : "",
                    "type", type != null ? type : "",
                    "steps", steps != null ? steps : List.of(),
                    "expectedResult", expectedResult != null ? expectedResult : "",
                    "tags", tags != null ? tags : List.of()
            );
        }
    }
}
