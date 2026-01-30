package com.example.ragollama.agent.analytics.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

@Schema(description = "DTO для запроса на анализ метрик тестирования")
public record TestMetricsAnalysisRequest(
        @Schema(description = "Количество последних дней для анализа", requiredMode = Schema.RequiredMode.REQUIRED, defaultValue = "30")
        @Min(1) @Max(90) @NotNull
        Integer days
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("days", days));
    }
}
