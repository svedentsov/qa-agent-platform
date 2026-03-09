package com.example.ragollama.agent;

import reactor.core.publisher.Mono;

/**
 * Интерфейс для L2 инструментов — атомарных детерминированных операций.
 * <p>
 * ToolAgent не требует LLM для выполнения, выполняет одну чётко определённую задачу.
 * Примеры: чтение файла, HTTP-запрос, парсинг данных.
 * <p>
 * Реализации должны предоставлять детерминированные операции без побочных эффектов
 * или с предсказуемыми побочными эффектами.
 * <p>
 * Этот интерфейс является маркерным и указывает, что агент является L2 инструментом.
 * Конкретные реализации могут предоставлять свои методы для работы с инструментами.
 */
public interface ToolAgent extends QaAgent {

    /**
     * Проверяет доступность инструмента по имени.
     * <p>
     * По умолчанию возвращает false. Реализации должны переопределить
     * этот метод для проверки доступности своих инструментов.
     *
     * @param toolName имя инструмента
     * @return true если инструмент доступен
     */
    default boolean hasTool(String toolName) {
        return false;
    }

    /**
     * Выполняет инструмент по имени.
     * <p>
     * По умолчанию выбрасывает UnsupportedOperationException.
     * Реализации должны переопределить этот метод для поддержки выполнения инструментов.
     *
     * @param toolName имя инструмента
     * @param input    входные данные
     * @param <TInput> тип входных данных
     * @param <TOutput> тип выходных данных
     * @return Mono с результатом выполнения
     * @throws UnsupportedOperationException если инструмент не поддерживается
     */
    default <TInput, TOutput> Mono<TOutput> executeTool(String toolName, TInput input) {
        throw new UnsupportedOperationException(
                "Tool '" + toolName + "' execution not supported. Override executeTool() in " + getClass().getSimpleName());
    }
}
