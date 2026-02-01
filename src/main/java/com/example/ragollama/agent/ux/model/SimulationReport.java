package com.example.ragollama.agent.ux.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о симуляции поведения пользователя")
public record SimulationReport(
        String goal,
        List<AgentCommand> steps,
        String finalOutcome,
        String summary
) {
}
