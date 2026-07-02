package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Ошибка агентской среды, после которой можно сохранить контрольную точку и продолжить через повторный вход.
 */
public class AgentRuntimeRecoverableException extends RuntimeException {

    private final List<Map<String, Object>> trace;

    public AgentRuntimeRecoverableException(String message, List<Map<String, Object>> trace) {
        super(message);
        this.trace = trace == null
                ? List.of()
                : trace.stream()
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    public List<Map<String, Object>> trace() {
        return trace;
    }
}
