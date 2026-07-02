package com.svedentsov.qa.orchestration.runtime;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная сводка трассы жизненного цикла агентской сессии.
 */
record AgentSessionLifecycleTraceSummary(
        UUID sessionId,
        UUID activeTaskId,
        String status,
        String resumeReason,
        int restartCount,
        boolean cleanShutdownMarker,
        boolean activeProcessGuard,
        boolean resumePending,
        Instant updatedAt
) {

    static AgentSessionLifecycleTraceSummary from(AgentSessionLifecycleService.AgentSessionLifecycleState state) {
        return new AgentSessionLifecycleTraceSummary(
                state.sessionId(),
                state.activeTaskId(),
                state.status().name(),
                state.resumeReason(),
                state.restartCount(),
                state.cleanShutdownMarker(),
                state.activeProcessGuard(),
                state.resumePending(),
                state.updatedAt()
        );
    }

    AgentSessionLifecycleTraceSummary {
        status = AgentRuntimeRedactor.redactText(status);
        resumeReason = AgentRuntimeRedactor.redactText(resumeReason);
    }

    Map<String, Object> toMap() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("sessionId", sessionId == null ? "" : AgentRuntimeRedactor.redactText(sessionId.toString()));
        summary.put("activeTaskId", activeTaskId == null ? "" : AgentRuntimeRedactor.redactText(activeTaskId.toString()));
        summary.put("status", status);
        summary.put("resumeReason", resumeReason == null ? "" : resumeReason);
        summary.put("restartCount", restartCount);
        summary.put("cleanShutdownMarker", cleanShutdownMarker);
        summary.put("activeProcessGuard", activeProcessGuard);
        summary.put("resumePending", resumePending);
        summary.put("updatedAt", updatedAt == null ? "" : updatedAt.toString());
        return AgentRuntimeImmutableMaps.copyNullableValues(summary);
    }
}
