package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Запрос на приоритизацию тест-кейса.
 */
@Schema(description = "Запрос на приоритизацию тест-кейса")
public record TestCasePrioritizeRequest(
        @Schema(description = "Тест-кейс для приоритизации", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        TestCaseData testCase,

        @Schema(description = "История использования тест-кейса")
        List<UsageHistoryEntry> usageHistory,

        @Schema(description = "История дефектов")
        List<DefectHistoryEntry> defectHistory,

        @Schema(description = "Бизнес-контекст и влияние")
        String businessImpact
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "testCase", testCase != null ? testCase.toMap() : Map.of(),
                "usageHistory", usageHistory != null ?
                        usageHistory.stream().map(UsageHistoryEntry::toMap).toList() : List.of(),
                "defectHistory", defectHistory != null ?
                        defectHistory.stream().map(DefectHistoryEntry::toMap).toList() : List.of(),
                "businessImpact", businessImpact != null ? businessImpact : ""
        ));
    }

    @Schema(description = "Данные тест-кейса")
    public record TestCaseData(
            String id,
            String title,
            String description,
            String type,
            String priority
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "id", id != null ? id : "",
                    "title", title != null ? title : "",
                    "description", description != null ? description : "",
                    "type", type != null ? type : "",
                    "priority", priority != null ? priority : ""
            );
        }
    }

    @Schema(description = "Запись истории использования")
    public record UsageHistoryEntry(
            LocalDateTime date,
            String executedBy,
            boolean passed,
            long durationMs
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "date", date != null ? date.toString() : "",
                    "executedBy", executedBy != null ? executedBy : "",
                    "passed", passed,
                    "durationMs", durationMs
            );
        }
    }

    @Schema(description = "Запись истории дефектов")
    public record DefectHistoryEntry(
            String defectId,
            String severity,
            String description,
            LocalDateTime foundDate,
            boolean isResolved
    ) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "defectId", defectId != null ? defectId : "",
                    "severity", severity != null ? severity : "",
                    "description", description != null ? description : "",
                    "foundDate", foundDate != null ? foundDate.toString() : "",
                    "isResolved", isResolved
            );
        }
    }
}
