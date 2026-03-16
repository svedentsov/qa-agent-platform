package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.tms.application.service.agents.core.AgentMode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Компонент для выбора стратегии выполнения.
 * <p>
 * Анализирует контекст и режим агента для определения оптимальной стратегии:
 * - SINGLE: один skill
 * - COMBINED: параллельное выполнение нескольких skills
 * - SEQUENTIAL: последовательное выполнение с передачей контекста
 * - AUTO: автоматический выбор на основе анализа контекста
 * - ADAPTIVE: адаптивный выбор с учётом истории и метрик
 */
@Slf4j
@Component
public class StrategyResolver {

    private final Map<ExecutionMode, ExecutionStrategy> strategies;

    public StrategyResolver(List<ExecutionStrategy> strategyList) {
        this.strategies = new java.util.EnumMap<>(ExecutionMode.class);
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
     * @return стратегия выполнения
     */
    public Optional<ExecutionStrategy> resolve(AgentMode mode) {
        ExecutionMode executionMode = toExecutionMode(mode);
        ExecutionStrategy strategy = strategies.get(executionMode);

        if (strategy == null) {
            log.warn("No strategy found for mode: {}, falling back to ADAPTIVE", mode);
            strategy = strategies.get(ExecutionMode.ADAPTIVE);
        }

        return Optional.ofNullable(strategy);
    }

    /**
     * Разрешает стратегию выполнения на основе контекста и режима.
     *
     * @param context контекст агента
     * @param mode    режим выполнения
     * @return стратегия выполнения
     */
    public Optional<ExecutionStrategy> resolve(AgentContext context, AgentMode mode) {
        // Если режим AUTO, анализируем контекст для выбора стратегии
        if (mode == AgentMode.AUTO) {
            ExecutionMode inferredMode = inferModeFromContext(context);
            log.debug("AUTO mode: inferred {} from context", inferredMode);
            return Optional.ofNullable(strategies.get(inferredMode));
        }

        return resolve(mode);
    }

    /**
     * Возвращает все зарегистрированные стратегии.
     *
     * @return карта стратегий по режимам
     */
    public Map<ExecutionMode, ExecutionStrategy> getStrategies() {
        return Map.copyOf(strategies);
    }

    /**
     * Проверяет наличие стратегии для режима.
     *
     * @param mode режим выполнения
     * @return true если стратегия доступна
     */
    public boolean hasStrategy(ExecutionMode mode) {
        return strategies.containsKey(mode);
    }

    // ==================== Private Methods ====================

    /**
     * Преобразует AgentMode в ExecutionMode.
     */
    private ExecutionMode toExecutionMode(AgentMode mode) {
        if (mode == null) {
            return ExecutionMode.ADAPTIVE;
        }

        return switch (mode) {
            case SINGLE -> ExecutionMode.SINGLE;
            case COMBINED -> ExecutionMode.COMBINED;
            case SEQUENTIAL -> ExecutionMode.SEQUENTIAL;
            case AUTO -> ExecutionMode.AUTO;
            case ADAPTIVE -> ExecutionMode.ADAPTIVE;
            case BATCH -> ExecutionMode.BATCH;
        };
    }

    /**
     * Выводит режим выполнения из контекста.
     */
    private ExecutionMode inferModeFromContext(AgentContext context) {
        // Проверяем количество skills
        @SuppressWarnings("unchecked")
        List<String> skillNames = (List<String>) context.getInput("skillNames");

        if (skillNames == null || skillNames.isEmpty()) {
            // Нет явных skills — используем AUTO для автоматического выбора
            return ExecutionMode.AUTO;
        }

        if (skillNames.size() == 1) {
            return ExecutionMode.SINGLE;
        }

        // Проверяем, нужно ли последовательное выполнение
        String executionType = (String) context.getInput("executionType");
        if ("sequential".equalsIgnoreCase(executionType)) {
            return ExecutionMode.SEQUENTIAL;
        }

        // По умолчанию — параллельное выполнение
        return ExecutionMode.COMBINED;
    }
}