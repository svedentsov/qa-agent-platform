package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Стратегический план по портфелю проектов")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PortfolioStrategyReport(
        String quarterlyGoal,
        List<StrategicInitiative> initiatives
) {
}
