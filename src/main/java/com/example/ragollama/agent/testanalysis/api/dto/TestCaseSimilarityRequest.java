package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на поиск похожих тест-кейсов.
 */
@Schema(description = "Запрос на поиск похожих тест-кейсов")
public record TestCaseSimilarityRequest(
        @Schema(description = "Тест-кейс для поиска похожих", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TestCaseData testCase,

        @Schema(description = "ID проекта для поиска (опционально)", example = "550e8400-e29b-41d4-a716-446655440000")
        String projectId,

        @Schema(description = "Минимальная оценка схожести (0.0 - 1.0)", example = "0.7")
        @Min(0)
        @Max(1)
        double minSimilarity,

        @Schema(description = "Максимальное количество результатов", example = "10")
        @Min(1)
        @Max(50)
        int maxResults
) {
    public TestCaseSimilarityRequest {
        if (minSimilarity <= 0) {
            minSimilarity = 0.7;
        }
        if (maxResults <= 0) {
            maxResults = 10;
        }
    }

    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "testCase", testCase != null ? testCase.toMap() : Map.of(),
                "projectId", projectId != null ? projectId : "",
                "minSimilarity", minSimilarity,
                "maxResults", maxResults
        ));
    }

    @Schema(description = "Данные тест-кейса")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String type,
            String status,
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
                    "status", status != null ? status : "",
                    "steps", steps != null ? steps : List.of(),
                    "expectedResult", expectedResult != null ? expectedResult : "",
                    "tags", tags != null ? tags : List.of()
            );
        }
    }
}
