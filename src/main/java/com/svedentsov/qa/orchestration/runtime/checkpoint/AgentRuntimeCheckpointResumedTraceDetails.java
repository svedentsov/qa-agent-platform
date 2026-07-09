package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Детали события трассы для ручного возобновления восстанавливаемой контрольной точки.
 */
record AgentRuntimeCheckpointResumedTraceDetails(
        UUID taskId,
        UUID sessionId,
        String checkpointId,
        String marker,
        String actor
) {

    AgentRuntimeCheckpointResumedTraceDetails {
        checkpointId = safeText(checkpointId, "");
        marker = safeText(marker, "");
        actor = safeText(actor, "agent-runtime-user");
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskId", taskId == null ? "" : taskId.toString());
        details.put("sessionId", sessionId == null ? "" : sessionId.toString());
        details.put("checkpointId", checkpointId);
        details.put("marker", marker);
        details.put("actor", actor);
        details.put("resumed", true);
        details.put("payloadRedacted", true);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String safeText(Object value, String fallback) {
        return AgentRuntimeRedactor.redactText(
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(value, fallback)
        );
    }
}
