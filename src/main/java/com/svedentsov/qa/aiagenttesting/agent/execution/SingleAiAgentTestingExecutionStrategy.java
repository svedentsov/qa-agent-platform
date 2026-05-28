package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SingleAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final SequentialAiAgentTestingExecutionStrategy delegate;

    public SingleAiAgentTestingExecutionStrategy(SequentialAiAgentTestingExecutionStrategy delegate) {
        this.delegate = delegate;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.SINGLE;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> oneSkill = plan.skillNames().isEmpty()
                ? List.of()
                : List.of(plan.skillNames().get(0));
        return delegate.execute(context, new AiAgentTestingExecutionPlan(AiAgentTestingExecutionMode.SEQUENTIAL, oneSkill, true))
                .map(report -> report(AiAgentTestingExecutionMode.SINGLE, report.results()));
    }
}
