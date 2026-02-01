package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

import java.util.Map;

@Schema(description = "DTO для запроса на анализ 'плавающих' тестов")
public record FlakyTestAnalysisRequest(
        @Schema(description = "JUnit XML отчет из текущей сборки", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Отчет о текущем прогоне не может быть пустым")
        String currentTestReportContent,

        @Schema(description = "JUnit XML отчет из эталонной сборки (main/master)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Отчет об эталонном прогоне не может быть пустым")
        String baselineTestReportContent
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "currentTestReportContent", currentTestReportContent,
                "baselineTestReportContent", baselineTestReportContent
        ));
    }
}
