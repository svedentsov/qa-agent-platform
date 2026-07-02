package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель контекста агентской среды, который используется при возврате результата подтверждения обратно в чат.
 */
record AgentRuntimeApprovalEffectiveRuntimeContext(
        Map<String, Object> persistedRuntimeContext,
        AgentRuntimeObservation execution
) {

    private static final String PARENT_EXECUTION_ID = "parentExecutionId";
    private static final String CHILD_EXECUTION_ID = "childExecutionId";
    private static final String PARENT_TRACE_ID = "parentTraceId";
    private static final String TARGET = "target";
    private static final String SUBAGENT_TARGET = "subagentTarget";
    private static final String EXECUTION_CAPABILITY_NAME = "executionCapabilityName";

    AgentRuntimeApprovalEffectiveRuntimeContext {
        persistedRuntimeContext = AgentRuntimeApprovalContextValues.mapValue(persistedRuntimeContext);
    }

    Map<String, Object> toMap() {
        Map<String, Object> effective = new LinkedHashMap<>(persistedRuntimeContext);
        Map<String, Object> details = execution == null ? Map.of() : execution.details();
        copyIfAbsent(effective, details, PARENT_EXECUTION_ID);
        copyIfAbsent(effective, details, CHILD_EXECUTION_ID);
        copyIfAbsent(effective, details, PARENT_TRACE_ID);
        copyIfAbsent(effective, details, TARGET, SUBAGENT_TARGET);
        if (execution != null && hasText(execution.capabilityName())) {
            effective.putIfAbsent(EXECUTION_CAPABILITY_NAME, execution.capabilityName());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(effective);
    }

    private static void copyIfAbsent(Map<String, Object> target, Map<String, Object> source, String key) {
        copyIfAbsent(target, source, key, key);
    }

    private static void copyIfAbsent(Map<String, Object> target, Map<String, Object> source, String sourceKey, String targetKey) {
        if (source == null || hasMeaningfulValue(target.get(targetKey))) {
            return;
        }
        Object value = source.get(sourceKey);
        if (hasMeaningfulValue(value)) {
            target.put(targetKey, value);
        }
    }

    private static boolean hasMeaningfulValue(Object value) {
        if (value == null) {
            return false;
        }
        return !(value instanceof String text) || !text.isBlank();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
