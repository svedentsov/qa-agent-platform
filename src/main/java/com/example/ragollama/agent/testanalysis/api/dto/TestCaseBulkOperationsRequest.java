package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на массовые операции над тест-кейсами.
 */
@Schema(description = "Запрос на массовые операции над тест-кейсами")
public record TestCaseBulkOperationsRequest(
        @Schema(description = "Список тест-кейсов для обработки", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty(message = "Список тест-кейсов не может быть пустым")
        List<TestCaseData> testCases,

        @Schema(description = "Тип операции", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "DUPLICATE_DETECTION | MERGE_TAGS | STATUS_CHANGE | PRIORITY_CHANGE")
        @NotBlank
        String operationType,

        @Schema(description = "Целевое значение для операции (например, новый статус или приоритет)")
        String targetValue,

        @Schema(description = "Дополнительные опции операции")
        Map<String, Object> options
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "testCases", testCases != null ?
                        testCases.stream().map(TestCaseData::toMap).toList() : List.of(),
                "operationType", operationType != null ? operationType : "",
                "targetValue", targetValue != null ? targetValue : "",
                "options", options != null ? options : Map.of()
        ));
    }

    @Schema(description = "Данные тест-кейса для массовых операций")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String type,
            String status,
            String priority,
            List<String> tags,
            List<String> steps
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "id", id != null ? id : "",
                    "title", title != null ? title : "",
                    "description", description != null ? description : "",
                    "type", type != null ? type : "",
                    "status", status != null ? status : "",
                    "priority", priority != null ? priority : "",
                    "tags", tags != null ? tags : List.of(),
                    "steps", steps != null ? steps : List.of()
            );
        }
    }
}
