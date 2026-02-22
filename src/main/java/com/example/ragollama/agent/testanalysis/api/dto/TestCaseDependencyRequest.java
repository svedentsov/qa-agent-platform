package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на анализ зависимостей тест-кейса.
 */
@Schema(description = "Запрос на анализ зависимостей между тест-кейсами")
public record TestCaseDependencyRequest(
        @Schema(description = "Целевой тест-кейс", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TestCaseData targetTestCase,

        @Schema(description = "Связанные тест-кейсы для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty
        List<TestCaseData> relatedTestCases
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "targetTestCase", targetTestCase != null ? targetTestCase.toMap() : Map.of(),
                "relatedTestCases", relatedTestCases != null ?
                        relatedTestCases.stream().map(TestCaseData::toMap).toList() : List.of()
        ));
    }

    @Schema(description = "Данные тест-кейса")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String preconditions,
            List<String> steps,
            String expectedResult
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "id", id != null ? id : "",
                    "title", title != null ? title : "",
                    "description", description != null ? description : "",
                    "preconditions", preconditions != null ? preconditions : "",
                    "steps", steps != null ? steps : List.of(),
                    "expectedResult", expectedResult != null ? expectedResult : ""
            );
        }
    }
}
