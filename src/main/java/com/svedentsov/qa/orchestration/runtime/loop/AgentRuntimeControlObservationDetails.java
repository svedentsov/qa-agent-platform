package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали наблюдения о примененной управляющей команде агентской среды.
 */
record AgentRuntimeControlObservationDetails(AgentRuntimeControlCommand command) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", command.type().name());
        details.put("actorUserId", command.actorUserId() == null ? "" : AgentRuntimeRedactor.redactText(command.actorUserId()));
        details.put("requestedAt", command.requestedAt().toString());
        details.put("taskId", command.taskId() == null ? "" : command.taskId().toString());
        details.put("sessionId", command.sessionId() == null ? "" : command.sessionId().toString());
        details.put("messageLength", length(command.message()));
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }
}
