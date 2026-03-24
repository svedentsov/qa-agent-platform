package com.svedentsov.rag.agent.strategy.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Результат оценки ценности документа (KVI)")
public record ValueAssessmentResult(
        int finalScore,
        Map<String, Integer> scoreBreakdown
) {
}
