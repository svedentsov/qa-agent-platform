package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import reactor.core.publisher.Mono;

public interface AiAgentTestingExecutionStrategy {

    AiAgentTestingExecutionMode getMode();

    Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan);
}
