package com.example.ragollama.agent.executive.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о производительности инженерных процессов")
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineeringEfficiencyReport(
        String summary,
        List<ProcessBottleneck> bottlenecks,
        List<String> recommendations
) {
    @Schema(description = "Одно обнаруженное 'узкое место' в процессе разработки")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessBottleneck(
            String area,
            String description,
            String impact
    ) {
    }
}
