package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Структурированная оценка экономического влияния от LLM")
@JsonIgnoreProperties(ignoreUnknown = true)
public record EconomicImpactAssessment(
        int estimatedDevHoursToFix,
        int estimatedSupportTicketsPerMonth,
        int potentialUserImpactPercentage,
        String summary
) {
}
