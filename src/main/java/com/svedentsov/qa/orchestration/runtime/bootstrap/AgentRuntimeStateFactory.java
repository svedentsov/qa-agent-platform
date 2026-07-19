package com.svedentsov.qa.orchestration.runtime.bootstrap;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AgentRuntimeStateFactory {
    private final AgentRuntimeBudgetFactory budgetFactory;
    private final AgentRuntimeCapabilitySnapshotProvider snapshotProvider;
    private final OrchestrationTimeSource timeSource;

    public AgentRuntimeStateFactory(
            AgentRuntimeBudgetFactory budgetFactory,
            AgentRuntimeCapabilitySnapshotProvider snapshotProvider,
            OrchestrationTimeSource timeSource
    ) {
        this.budgetFactory = budgetFactory;
        this.snapshotProvider = snapshotProvider;
        this.timeSource = timeSource;
    }

    public AgentRuntimeBootstrapState create(UniversalRequest request, AgentContext context) {
        Instant now = timeSource.now();
        AgentRuntimeBudget budget = budgetFactory.create(request, context, now);
        AgentRuntimeDeadline deadline = AgentRuntimeDeadline.resolve(context, budget.maxDurationSeconds(), now);
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget);
        AgentContext withBudget = context == null
                ? new AgentContext(payload)
                : new AgentContext(context.sessionId(), context.traceId(), payload);
        AgentContext runtimeContext = deadline.attach(withBudget);
        AgentRuntimeState state = new AgentRuntimeState(
                request, runtimeContext, snapshotProvider.fresh(request, runtimeContext), List.of(), 0);
        return new AgentRuntimeBootstrapState(state, budget, deadline);
    }
}
