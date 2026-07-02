package com.svedentsov.qa.agent.analytics.api.dto;

import com.svedentsov.qa.agent.AgentContext;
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
    @Schema(description = "Данные одной метрики для базового уровня и канареечного варианта")
    public record MetricData(
            @ArraySchema(schema = @Schema(type = "number"), minItems = 5, uniqueItems = false)
            @NotNull @Size(min = 5, message = "Требуется минимум 5 точек данных для базового уровня")
            List<Double> baselineValues,

            @ArraySchema(schema = @Schema(type = "number"), minItems = 5, uniqueItems = false)
            @NotNull @Size(min = 5, message = "Требуется минимум 5 точек данных для канареечного варианта")
            List<Double> canaryValues
    ) {
    }

    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("metricsData", this.metricsData));
    }
}
