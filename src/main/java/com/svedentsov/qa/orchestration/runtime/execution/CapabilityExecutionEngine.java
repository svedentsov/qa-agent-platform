package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.UUID;

/**
 * Единственная публичная граница выполнения решений планировщика.
 *
 * <p>Все производственные зависимости собираются заранее и передаются одним неизменяемым набором.
 * Движок не создаёт исполнители, не ищет необязательные зависимости и не поддерживает скрытые
 * запасные пути. Расширения подключаются через типизированный реестр возможностей.</p>
 */
@Service
public final class CapabilityExecutionEngine implements RuntimeCapabilityExecutor {

    private final AgentRuntimeCapabilityExecutionPipeline pipeline;

    CapabilityExecutionEngine(AgentRuntimeCapabilityExecutionDependencies dependencies) {
        this.pipeline = new AgentRuntimeCapabilityExecutionPipeline(dependencies);
    }

    @Override
    public Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        return pipeline.execute(decision, state, taskId);
    }

    public Mono<AgentRuntimeObservation> executeApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        return pipeline.executeApproved(decision, state, taskId, approvalId);
    }

    public Optional<AgentRuntimeObservation> preflightApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state
    ) {
        return pipeline.preflightApproved(decision, state);
    }
}
