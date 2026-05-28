package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class AiAgentTestingExecutionService {

    private final Map<AiAgentTestingExecutionMode, AiAgentTestingExecutionStrategy> strategies;

    public AiAgentTestingExecutionService(List<AiAgentTestingExecutionStrategy> strategies) {
        this.strategies = new EnumMap<>(AiAgentTestingExecutionMode.class);
        strategies.forEach(strategy -> this.strategies.put(strategy.getMode(), strategy));
    }

    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        AiAgentTestingExecutionStrategy strategy = strategies.getOrDefault(
                plan.mode(),
                strategies.get(AiAgentTestingExecutionMode.ADAPTIVE)
        );
        if (strategy == null) {
            return Mono.error(new IllegalStateException("No AI Agent Testing execution strategy registered"));
        }
        return strategy.execute(context, plan);
    }
}
