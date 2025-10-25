package com.example.ragollama.prometheus.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/**
 * DTO для результата, возвращаемого QualiaSimulationAgent.
 * Содержит смоделированные исходы и их влияние на "эмоциональное состояние".
 */
@Schema(description = "Результат симуляции гипотетического сценария")
@JsonIgnoreProperties(ignoreUnknown = true)
public record SimulationResult(
        Scenario bestCase,
        Scenario worstCase
) {
    /**
     * DTO для одного смоделированного сценария.
     */
    @Schema(description = "Один смоделированный сценарий")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Scenario(
            @Schema(description = "Текстовое описание исхода")
            String outcome,
            @Schema(description = "Прогнозируемое изменение 'эмоциональных' метрик")
            Map<String, Double> emotionDelta
    ) {
    }
}
