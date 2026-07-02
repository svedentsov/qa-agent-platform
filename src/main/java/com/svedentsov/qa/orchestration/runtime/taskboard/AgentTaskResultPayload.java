package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.Map;

/**
 * Типизированная граница JSON-результата исполнителя доски задач перед записью в хранилище.
 */
record AgentTaskResultPayload(Map<String, Object> values) {

    AgentTaskResultPayload {
        values = AgentRuntimeImmutableMaps.copyNestedStringKeys(values);
    }

    static AgentTaskResultPayload fromWorker(Map<String, Object> values) {
        return new AgentTaskResultPayload(values);
    }

    Map<String, Object> redactedValues() {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactMap(values));
    }
}
