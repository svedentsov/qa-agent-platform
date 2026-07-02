package com.svedentsov.qa.agenttesting.agent.execution;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Выбирает стратегию выполнения тестирования AI-агентов по режиму с резервным ADAPTIVE.
 */
@Slf4j
@Component("agentTestingStrategyResolver")
public class StrategyResolver {

    private final Map<AiAgentTestingExecutionMode, AiAgentTestingExecutionStrategy> strategies;

    public StrategyResolver(List<AiAgentTestingExecutionStrategy> strategyList) {
        this.strategies = new EnumMap<>(AiAgentTestingExecutionMode.class);
        for (AiAgentTestingExecutionStrategy strategy : strategyList) {
            strategies.put(strategy.getMode(), strategy);
        }
        log.info("Резолвер стратегий тестирования AI-агентов инициализирован: {} стратегий", strategies.size());
    }

    public AiAgentTestingExecutionStrategy resolve() {
        return resolve(AiAgentTestingExecutionMode.ADAPTIVE);
    }

    public AiAgentTestingExecutionStrategy resolve(AiAgentTestingExecutionMode mode) {
        AiAgentTestingExecutionMode target = mode == null ? AiAgentTestingExecutionMode.ADAPTIVE : mode;
        AiAgentTestingExecutionStrategy strategy = strategies.get(target);

        if (strategy != null) {
            return strategy;
        }

        log.warn("Для режима {} стратегия не найдена, используем ADAPTIVE", target);
        strategy = strategies.get(AiAgentTestingExecutionMode.ADAPTIVE);
        if (strategy == null) {
            throw new IllegalStateException("Резервная стратегия ADAPTIVE не зарегистрирована");
        }
        return strategy;
    }

    public AiAgentTestingExecutionStrategy resolve(String modeName) {
        if (modeName == null || modeName.isBlank()) {
            return resolve(AiAgentTestingExecutionMode.ADAPTIVE);
        }

        AiAgentTestingExecutionMode mode;
        try {
            mode = AiAgentTestingExecutionMode.valueOf(modeName.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Неизвестный режим выполнения тестирования AI-агентов '{}', используем ADAPTIVE", modeName);
            return resolve(AiAgentTestingExecutionMode.ADAPTIVE);
        }

        return resolve(mode);
    }

    public Map<AiAgentTestingExecutionMode, AiAgentTestingExecutionStrategy> getRegisteredStrategies() {
        return Map.copyOf(strategies);
    }
}
