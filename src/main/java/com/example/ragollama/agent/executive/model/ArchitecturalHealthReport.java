package com.example.ragollama.agent.executive.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о долгосрочном здоровье архитектуры")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ArchitecturalHealthReport(
        int overallHealthScore,
        String executiveSummary,
        List<ArchitecturalFinding> keyFindings
) {
    @Schema(description = "Одно ключевое архитектурное наблюдение")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArchitecturalFinding(
            String type,
            String severity,
            String description,
            String recommendation
    ) {
    }
}
