package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Минимальная полезная нагрузка результата для неуспешного выполнения задачи доски.
 */
record AgentTaskFailureResultPayload(String reason) {

    static AgentTaskFailureResultPayload fromReason(String reason) {
        return new AgentTaskFailureResultPayload(reason);
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (reason != null) {
            payload.put("reason", AgentRuntimeRedactor.redactText(reason));
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(payload);
    }
}
