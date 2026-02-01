package com.example.ragollama.agent.coverage.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Результат аудита покрытия для одного файла")
public record FileCoverageRisk(
        String filePath,
        double coveragePercentage,
        RiskLevel riskLevel,
        String summary
) {
    public enum RiskLevel {
        HIGH, MEDIUM, LOW, INFO
    }
}
