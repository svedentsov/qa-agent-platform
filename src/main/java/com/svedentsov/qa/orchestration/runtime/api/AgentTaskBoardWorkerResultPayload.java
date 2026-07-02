package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Резервная JSON-полезная нагрузка для ручного завершения или сбоя через API исполнителя доски задач.
 */
record AgentTaskBoardWorkerResultPayload(String message) {

    static AgentTaskBoardWorkerResultPayload fromMessage(String message) {
        return new AgentTaskBoardWorkerResultPayload(message);
    }

    static Map<String, Object> fromCommand(AgentTaskBoardApiDtos.WorkerCommand command, String defaultMessage) {
        if (command != null && command.result() != null && !command.result().isEmpty()) {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(
                    AgentRuntimeRedactor.redactNullableMap(command.result())
            );
        }
        return fromMessage(defaultMessage).toMap();
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", AgentRuntimeRedactor.redactText(message));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }
}
