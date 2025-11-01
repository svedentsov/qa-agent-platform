package com.example.ragollama.prometheus.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * DTO для запроса к симулятору "Что если?".
 *
 * @param hypotheticalGoal Текстовое описание гипотетической цели.
 */
@Schema(description = "Запрос на запуск симуляции 'Что если?'")
public record SimulationRequest(
        @Schema(description = "Описание гипотетической цели на естественном языке", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "Переписать весь модуль аутентификации с нуля")
        @NotBlank
        @Size(min = 10, max = 1000)
        String hypotheticalGoal
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("hypothetical_goal", this.hypotheticalGoal));
    }
}
