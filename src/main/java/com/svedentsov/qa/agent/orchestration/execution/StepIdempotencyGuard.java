package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Component
public class StepIdempotencyGuard {

    public static final String IDEMPOTENCY_KEY = "idempotencyKey";
    public static final String WORKFLOW_STEP_IDEMPOTENCY_KEY = "workflowStepIdempotencyKey";
    public static final String EXECUTED_IDEMPOTENCY_KEYS = "executedIdempotencyKeys";

    public Optional<String> duplicateReason(
            ComputableGraph.Node node,
            ExecutionState state,
            boolean requiresIdempotency,
            AgentContext context
    ) {
        if (!shouldApply(requiresIdempotency, context)) {
            return Optional.empty();
        }
        String key = keyFor(node, state);
        return executedKeys(state).contains(key)
                ? Optional.of("Workflow step '" + node.id() + "' already executed with idempotency key '" + key + "'.")
                : Optional.empty();
    }

    public AgentContext withIdempotencyKey(
            ComputableGraph.Node node,
            ExecutionState state,
            boolean requiresIdempotency,
            AgentContext context
    ) {
        if (!shouldApply(requiresIdempotency, context)) {
            return context;
        }
        Map<String, Object> payload = new LinkedHashMap<>(context.payload());
        String key = keyFor(node, state);
        payload.putIfAbsent(IDEMPOTENCY_KEY, key);
        payload.put(WORKFLOW_STEP_IDEMPOTENCY_KEY, key);
        payload.put("workflowStepId", node.id());
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    public void recordIfPresent(AgentContext context, ExecutionState state) {
        if (context == null || state == null || state.getAccumulatedContext() == null) {
            return;
        }
        Object rawKey = Optional.ofNullable(context.payload().get(WORKFLOW_STEP_IDEMPOTENCY_KEY))
                .orElse(context.payload().get(IDEMPOTENCY_KEY));
        if (rawKey == null || rawKey.toString().isBlank()) {
            return;
        }
        String key = rawKey.toString();
        List<String> keys = new ArrayList<>(executedKeys(state));
        if (!keys.contains(key)) {
            keys.add(key);
            state.getAccumulatedContext().put(EXECUTED_IDEMPOTENCY_KEYS, keys);
        }
    }

    private boolean shouldApply(boolean requiresIdempotency, AgentContext context) {
        return requiresIdempotency && !isDryRun(context);
    }

    private String keyFor(ComputableGraph.Node node, ExecutionState state) {
        UUID executionId = state.getId();
        String executionPart = executionId == null ? "workflow" : executionId.toString();
        return executionPart + ":" + node.id() + ":" + node.agentName();
    }

    private List<String> executedKeys(ExecutionState state) {
        if (state == null || state.getAccumulatedContext() == null) {
            return List.of();
        }
        Object raw = state.getAccumulatedContext().get(EXECUTED_IDEMPOTENCY_KEYS);
        if (raw instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .toList();
        }
        return List.of();
    }

    private boolean isDryRun(AgentContext context) {
        Object dryRun = context.payload().get("dryRun");
        return dryRun instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(dryRun));
    }
}
