package com.example.ragollama.agent.strategy.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/**
 * DTO для результата оценки ценности документа.
 *
 * @param finalScore     Итоговый "Индекс Ценности Знаний" (KVI) от 0 до 100.
 * @param scoreBreakdown Разбивка оценки по компонентам (связность, актуальность, авторитетность).
 */
@Schema(description = "Результат оценки ценности документа (KVI)")
public record ValueAssessmentResult(
        int finalScore,
        Map<String, Integer> scoreBreakdown
) {
}
