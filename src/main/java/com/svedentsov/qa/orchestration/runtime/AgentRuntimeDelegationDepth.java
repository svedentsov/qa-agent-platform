package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;

/**
 * Единая точка чтения глубины делегированной агентской среды из JSON-подобной полезной нагрузки контекста.
 */
final class AgentRuntimeDelegationDepth {

    private AgentRuntimeDelegationDepth() {
    }

    static int from(AgentRuntimeState state) {
        if (state == null || state.context() == null) {
            return 0;
        }
        return fromPayload(state.context().payload());
    }

    static int fromPayload(Map<String, Object> payload) {
        if (payload == null) {
            return 0;
        }
        Object value = payload.get(AgentSubtaskService.DELEGATION_DEPTH_KEY);
        if (value instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        if (value != null) {
            try {
                return Math.max(0, Integer.parseInt(value.toString()));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    static boolean isDelegatedRuntime(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return false;
        }
        Object delegated = state.context().payload().get(AgentSubtaskService.DELEGATED_RUNTIME_KEY);
        return Boolean.TRUE.equals(delegated) || fromPayload(state.context().payload()) > 0;
    }
}
