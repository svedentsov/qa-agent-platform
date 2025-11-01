package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.EmotionEventLog;
import lombok.Builder;

import java.util.List;
import java.util.Map;

/**
 * DTO, инкапсулирующий "Убеждения" (Beliefs) системы в текущий момент.
 * Является снимком мира, на основе которого L6 принимает решения.
 *
 * @param emotionState   Текущее "эмоциональное" состояние.
 * @param recentMemories Сводка о последних выполненных задачах.
 * @param systemMetrics  Карта с ключевыми системными метриками (заглушка).
 * @param recentEvents   Список последних событий, повлиявших на состояние.
 */
@Builder
public record Beliefs(
        AiEmotionState emotionState,
        List<Map<String, Object>> recentMemories,
        Map<String, Double> systemMetrics,
        List<EmotionEventLog> recentEvents
) {
}
