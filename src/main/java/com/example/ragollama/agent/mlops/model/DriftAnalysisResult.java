package com.example.ragollama.agent.mlops.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Результат статистического анализа дрейфа для одного признака")
public record DriftAnalysisResult(
        String featureName,
        double psiScore,
        DriftLevel driftLevel,
        String details
) {
    public enum DriftLevel {
        NO_DRIFT, MODERATE_DRIFT, SEVERE_DRIFT
    }
}
