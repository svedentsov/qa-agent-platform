package com.example.ragollama.iac;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Определяет контракт для стратегии активации автономного агента.
 * <p>
 * Каждая реализация инкапсулирует логику принятия решения: должен ли
 * обернутый агент "проснуться" и отреагировать на конкретное событие.
 */
public interface ActivationStrategy {

    /**
     * Проверяет, должен ли агент быть активирован этим событием.
     *
     * @param event Событие с "Классной доски".
     * @return `true`, если агент должен быть активирован.
     */
    boolean shouldActivate(BlackboardEvent event);

    /**
     * Преобразует событие в {@link AgentContext} для выполнения агента.
     *
     * @param event Событие, вызвавшее активацию.
     * @return {@link Mono} с контекстом для агента. Может быть асинхронным,
     *         если для создания контекста нужно запросить доп. данные.
     */
    Mono<AgentContext> createContext(BlackboardEvent event);

    /**
     * Преобразует результат работы агента в новое событие для "Классной доски".
     *
     * @param result Результат выполнения агента.
     * @return Новое событие для публикации.
     */
    BlackboardEvent createResultEvent(AgentResult result);
}
