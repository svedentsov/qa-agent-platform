package com.example.ragollama.agent.mlops.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Финальный отчет об анализе дрейфа признаков")
@JsonIgnoreProperties(ignoreUnknown = true)
public record DriftReport(
        String overallVerdict,
        String executiveSummary,
        List<DriftAnalysisResult> detailedAnalysis
) {
}
