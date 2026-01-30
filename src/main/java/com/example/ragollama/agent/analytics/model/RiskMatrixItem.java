package com.example.ragollama.agent.analytics.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Один элемент на матрице рисков")
public record RiskMatrixItem(
        String filePath,
        int likelihoodScore,
        int impactScore,
        Map<String, Object> justification
) {
}
