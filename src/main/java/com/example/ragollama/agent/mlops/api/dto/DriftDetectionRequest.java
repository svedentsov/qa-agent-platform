package com.example.ragollama.agent.mlops.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.Map;

@Schema(description = "DTO для запроса на анализ дрейфа признаков")
public record DriftDetectionRequest(
        @Schema(description = "Эталонный набор данных (например, из обучающей выборки)")
        @NotEmpty
        List<@Valid Map<String, Object>> baselineData,

        @Schema(description = "Текущий набор данных из продакшена для сравнения")
        @NotEmpty
        List<@Valid Map<String, Object>> productionData
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "baselineData", this.baselineData,
                "productionData", this.productionData
        ));
    }
}
