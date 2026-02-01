package com.example.ragollama.agent.strategy.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "Ключевые показатели здоровья для одного проекта")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProjectHealthSummary {
    private String projectId;
    private String projectName;
    private int overallHealthScore;
    private double testPassRate;
    private double codeComplexityScore;
    private int criticalAlertsCount;
}
