package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import java.util.Map;
import java.util.Objects;

/**
 * Хранит компактный набор данных Deterministic Command Execution Request, передаваемый внутри контура детерминированных команд agent runtime.
 */
public record DeterministicCommandExecutionRequest(
        DeterministicCommandExtraction command,
        Map<String, Object> context,
        AgentRuntimeState runtimeState
) {
    public static final String CONFIRMED_CONTEXT_KEY = "confirmed";
    public static final String APPROVAL_SATISFIED_CONTEXT_KEY = "approvalSatisfied";

    public DeterministicCommandExecutionRequest {
        Objects.requireNonNull(command, "command");
        context = context == null ? Map.of() : Map.copyOf(context);
    }

    public DeterministicCommandExecutionRequest(
            DeterministicCommandExtraction command,
            Map<String, Object> context
    ) {
        this(command, context, null);
    }

    public DeterministicCommandExecutionRequest(DeterministicCommandExtraction command) {
        this(command, Map.of(), null);
    }

    public boolean confirmed() {
        return truthy(context.get(CONFIRMED_CONTEXT_KEY))
                || truthy(context.get(APPROVAL_SATISFIED_CONTEXT_KEY));
    }

    private boolean truthy(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String string && !string.isBlank()) {
            return Boolean.parseBoolean(string.trim());
        }
        return false;
    }
}
