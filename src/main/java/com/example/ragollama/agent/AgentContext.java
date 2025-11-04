package com.example.ragollama.agent;

import java.util.Map;
import java.util.Optional;

/**
 * Контекстный объект-контейнер, передающий данные для работы QA-агента.
 * <p>
 * Этот record является универсальной структурой для передачи любых данных,
 * необходимых для выполнения задачи. Использование {@code Map<String, Object>}
 * обеспечивает максимальную гибкость. В эту версию добавлен типобезопасный
 * метод доступа к данным.
 *
 * @param payload Карта, содержащая входные данные. Ключи должны быть
 *                заранее определены и документированы для каждого агента.
 *                Примеры ключей: "bugReportText", "gitDiff", "prUrl", "logContent".
 */
public record AgentContext(
        Map<String, Object> payload
) {
    /**
     * Типобезопасно извлекает значение из payload.
     *
     * @param key   Ключ.
     * @param type  Класс ожидаемого типа.
     * @param <T>   Ожидаемый тип.
     * @return {@link Optional} со значением, если оно найдено и имеет правильный тип.
     */
    public <T> Optional<T> getPayloadValue(String key, Class<T> type) {
        Object value = payload.get(key);
        if (type.isInstance(value)) {
            return Optional.of(type.cast(value));
        }
        return Optional.empty();
    }
}
