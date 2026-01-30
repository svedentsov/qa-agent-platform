package com.example.ragollama.agent.analytics.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Отчет об экономической оценке дефекта или технического долга")
public record DefectEconomicReport(
        String subject,
        double costOfRemediation,
        double costOfInactionPerMonth,
        String summary,
        EconomicImpactAssessment assessmentDetails
) {
}
