package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Описание одной стратегической инициативы")
@JsonIgnoreProperties(ignoreUnknown = true)
public record StrategicInitiative(
        String title,
        String problem,
        String expectedOutcome,
        List<String> keyProjects,
        List<String> successKpis
) {
}
