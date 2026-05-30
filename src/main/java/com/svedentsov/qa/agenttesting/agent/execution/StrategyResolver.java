package com.svedentsov.qa.agenttesting.agent.execution;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves AI Agent Testing execution strategy by mode with ADAPTIVE fallback.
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
        log.info("AI Agent Testing strategy resolver initialized with {} strategies", strategies.size());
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

        log.warn("No strategy found for mode {}, falling back to ADAPTIVE", target);
        strategy = strategies.get(AiAgentTestingExecutionMode.ADAPTIVE);
        if (strategy == null) {
            throw new IllegalStateException("No fallback ADAPTIVE strategy registered");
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
            log.warn("Unknown AI Agent Testing execution mode '{}', using ADAPTIVE", modeName);
            return resolve(AiAgentTestingExecutionMode.ADAPTIVE);
        }

        return resolve(mode);
    }

    public Map<AiAgentTestingExecutionMode, AiAgentTestingExecutionStrategy> getRegisteredStrategies() {
        return Map.copyOf(strategies);
    }
}
