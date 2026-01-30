package com.example.ragollama.agent.analytics.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

@Schema(description = "DTO для запроса на канареечный анализ")
public record CanaryAnalysisRequest(
        @Schema(description = "Данные метрик для сравнения")
        @NotEmpty
        Map<String, @Valid MetricData> metricsData
) {
    @Schema(description = "Данные одной метрики для baseline и canary")
    public record MetricData(
            @ArraySchema(schema = @Schema(type = "number"), minItems = 5, uniqueItems = false)
            @NotNull @Size(min = 5, message = "Требуется минимум 5 точек данных для baseline")
            List<Double> baselineValues,

            @ArraySchema(schema = @Schema(type = "number"), minItems = 5, uniqueItems = false)
            @NotNull @Size(min = 5, message = "Требуется минимум 5 точек данных для canary")
            List<Double> canaryValues
    ) {
    }

    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("metricsData", this.metricsData));
    }
}
