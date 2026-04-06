package com.svedentsov.rag.agent.testanalysis.api.dto;

import com.svedentsov.rag.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на AI-ревью тест-кейса.
 */
@Schema(description = "Запрос на AI-ревью тест-кейса")
public record TestCaseReviewRequest(
        @Schema(description = "Тест-кейс для ревью", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TestCaseData testCase,

        @Schema(description = "Исходные требования для проверки покрытия")
        String requirements,

        @Schema(description = "Похожие тест-кейсы для сравнения")
        List<TestCaseData> similarTestCases
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "testCase", testCase != null ? testCase.toMap() : Map.of(),
                "requirements", requirements != null ? requirements : "",
                "similarTestCases", similarTestCases != null ?
                        similarTestCases.stream().map(TestCaseData::toMap).toList() : List.of()
        ));
    }

    @Schema(description = "Данные тест-кейса")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String type,
            String priority,
            List<TestStepData> steps,
            String expectedResult,
            List<String> tags
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "id", id != null ? id : "",
                    "title", title != null ? title : "",
                    "description", description != null ? description : "",
                    "type", type != null ? type : "",
                    "priority", priority != null ? priority : "",
                    "steps", steps != null ? steps.stream().map(TestStepData::toMap).toList() : List.of(),
                    "expectedResult", expectedResult != null ? expectedResult : "",
                    "tags", tags != null ? tags : List.of()
            );
        }
    }

    @Schema(description = "Данные шага тест-кейса")
    public record TestStepData(
            Integer order,
            String action,
            String testData,
            String expectedResult
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "order", order != null ? order : 0,
                    "action", action != null ? action : "",
                    "testData", testData != null ? testData : "",
                    "expectedResult", expectedResult != null ? expectedResult : ""
            );
        }
    }
}
