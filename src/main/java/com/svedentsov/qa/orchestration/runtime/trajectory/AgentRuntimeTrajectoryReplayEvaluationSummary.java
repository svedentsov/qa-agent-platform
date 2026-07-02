package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная сводка replay/eval результата, которую HTTP API сериализует как прежний JSON object.
 */
record AgentRuntimeTrajectoryReplayEvaluationSummary(
        String trajectoryStatus,
        Object fixtureType,
        int eventCount,
        String finalEvent,
        boolean containsError,
        Object contentStored,
        Object contextReferenceSetHash,
        Object contextReferenceCount,
        Object evidenceFreshnessStatus,
        Object evidenceStaleReason,
        Object redacted
) {

    public AgentRuntimeTrajectoryReplayEvaluationSummary {
        trajectoryStatus = safeText(trajectoryStatus);
        fixtureType = safeValue("fixtureType", fixtureType);
        finalEvent = safeText(finalEvent);
        contentStored = safeValue("contentStored", contentStored);
        contextReferenceSetHash = safeValue("contextReferenceSetHash", contextReferenceSetHash);
        contextReferenceCount = safeValue("contextReferenceCount", contextReferenceCount);
        evidenceFreshnessStatus = safeValue("evidenceFreshnessStatus", evidenceFreshnessStatus);
        evidenceStaleReason = safeValue("evidenceStaleReason", evidenceStaleReason);
        redacted = safeValue("redacted", redacted);
    }

    static AgentRuntimeTrajectoryReplayEvaluationSummary from(
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> replay,
            Map<String, Object> eval
    ) {
        return new AgentRuntimeTrajectoryReplayEvaluationSummary(
                trajectory.getStatus(),
                replay.get("fixtureType"),
                trajectory.getEventCount(),
                trajectory.getFinalEvent(),
                trajectory.isContainsError(),
                replay.get("contentStored"),
                firstNonNull(eval.get("contextReferenceSetHash"), replay.get("contextReferenceSetHash")),
                firstNonNull(eval.get("contextReferenceCount"), replay.get("contextReferenceCount")),
                eval.get("evidenceFreshnessStatus"),
                eval.get("evidenceStaleReason"),
                eval.get("redacted")
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("trajectoryStatus", trajectoryStatus);
        result.put("fixtureType", fixtureType);
        result.put("eventCount", eventCount);
        result.put("finalEvent", finalEvent);
        result.put("containsError", containsError);
        result.put("contentStored", contentStored);
        result.put("contextReferenceSetHash", contextReferenceSetHash);
        result.put("contextReferenceCount", contextReferenceCount);
        result.put("evidenceFreshnessStatus", evidenceFreshnessStatus);
        result.put("evidenceStaleReason", evidenceStaleReason);
        result.put("redacted", redacted);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static Object firstNonNull(Object first, Object second) {
        return first != null ? first : second;
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static Object safeValue(String key, Object value) {
        return value == null ? null : AgentRuntimeRedactor.redactValue(key, value);
    }
}
