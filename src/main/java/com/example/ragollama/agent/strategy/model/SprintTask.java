package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одна задача в плане на спринт")
@JsonIgnoreProperties(ignoreUnknown = true)
public record SprintTask(
        String title,
        String description,
        String priority
) {
}
