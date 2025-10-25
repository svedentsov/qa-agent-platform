package com.example.ragollama.genesis.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Обогащенный DTO для ответа от IDE-Симбиота.
 *
 * @param type        Тип сообщения ("VIOLATION").
 * @param violation   Описание конкретного нарушения.
 * @param principle   Нарушенный архитектурный принцип.
 * @param explanation Объяснение важности принципа.
 * @param suggestion  Предлагаемый исправленный фрагмент кода.
 * @param codeDiff    Машиночитаемый diff-патч для автоматического применения.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MentoringAnalysisResponse(
        String type,
        String violation,
        String principle,
        String explanation,
        String suggestion,
        String codeDiff
) {
}
