package com.svedentsov.qa.orchestration.runtime.control;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали события трассы, которое фиксирует команду плоскости управления в задаче жизненного цикла.
 */
record AgentRuntimeControlTraceDetails(
        AgentRuntimeControlCommand command,
        String status,
        boolean includeMutationFlag
) {

    static AgentRuntimeControlTraceDetails terminal(AgentRuntimeControlCommand command, String status) {
        return new AgentRuntimeControlTraceDetails(command, status, false);
    }

    static AgentRuntimeControlTraceDetails status(AgentRuntimeControlCommand command, String status) {
        return new AgentRuntimeControlTraceDetails(command, status, true);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", safeText(status));
        details.put("controlCommand", command.type().name());
        details.put("taskId", command.taskId() == null ? "" : command.taskId().toString());
        details.put("sessionId", command.sessionId() == null ? "" : command.sessionId().toString());
        details.put("actorUserId", safeText(command.actorUserId()));
        details.put("messageLength", command.message() == null ? 0 : command.message().length());
        details.put("requestedAt", command.requestedAt().toString());
        if (includeMutationFlag) {
            details.put("mutatesExecution", false);
        }
        return java.util.Collections.unmodifiableMap(details);
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }
}
