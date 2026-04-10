package com.svedentsov.qa.agent.executive.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.svedentsov.qa.agent.strategy.model.StrategicInitiative;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Стратегический план по развитию продуктового портфеля")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductStrategyReport(
        String quarterlyGoal,
        List<StrategicInitiative> initiatives
) {
}
