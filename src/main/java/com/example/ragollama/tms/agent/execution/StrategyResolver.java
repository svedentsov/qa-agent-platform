package com.example.ragollama.tms.agent.execution;

import com.example.ragollama.tms.agent.core.AgentMode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Компонент для выбора стратегии выполнения.
 * <p>
 * Анализирует режим агента для определения оптимальной стратегии:
 * - SINGLE: один skill
 * - COMBINED: параллельное выполнение нескольких skills
 * - SEQUENTIAL: последовательное выполнение с передачей контекста
 * - AUTO: автоматический выбор на основе анализа контекста
 * - ADAPTIVE: адаптивный выбор с учётом истории и метрик
 * - BATCH: пакетная обработка списка сущностей
 */
@Slf4j
@Component
public class StrategyResolver {

    private final Map<ExecutionMode, ExecutionStrategy> strategies;

    public StrategyResolver(List<ExecutionStrategy> strategyList) {
        this.strategies = new EnumMap<>(ExecutionMode.class);
        for (ExecutionStrategy strategy : strategyList) {
            strategies.put(strategy.getMode(), strategy);
            log.debug("Registered strategy for mode: {}", strategy.getMode());
        }
        log.info("StrategyResolver initialized with {} strategies", strategies.size());
    }

    /**
     * Разрешает стратегию выполнения на основе режима.
     *
     * @param mode режим выполнения
     * @return стратегия выполнения или null, если не найдена
     */
    public ExecutionStrategy resolve(AgentMode mode) {
        ExecutionMode executionMode = toExecutionMode(mode);
        ExecutionStrategy strategy = strategies.get(executionMode);

        if (strategy == null) {
            log.warn("No strategy found for mode: {}, falling back to ADAPTIVE", mode);
            strategy = strategies.get(ExecutionMode.ADAPTIVE);
        }

        return strategy;
    }

    /**
     * Преобразует AgentMode в ExecutionMode.
     */
    private ExecutionMode toExecutionMode(AgentMode mode) {
        if (mode == null) {
            return ExecutionMode.ADAPTIVE;
        }
        return mode.toExecutionMode();
    }
}