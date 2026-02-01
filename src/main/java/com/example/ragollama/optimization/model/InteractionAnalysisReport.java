package com.example.ragollama.optimization.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Отчет об анализе взаимодействий между агентами")
public record InteractionAnalysisReport(
        Map<String, Long> frequentPairs,
        Map<String, Long> frequentFailures
) {
}
