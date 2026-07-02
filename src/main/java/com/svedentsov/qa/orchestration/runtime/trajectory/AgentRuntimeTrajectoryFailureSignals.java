package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Сигналы, по которым replay fixture отличает успешные и проблемные траектории.
 */
record AgentRuntimeTrajectoryFailureSignals(
        boolean containsError,
        boolean fallback,
        boolean pendingApproval,
        boolean recoverableFailure,
        boolean hasFinalAnswerEvent
) {

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("containsError", containsError);
        result.put("fallback", fallback);
        result.put("pendingApproval", pendingApproval);
        result.put("recoverableFailure", recoverableFailure);
        result.put("hasFinalAnswerEvent", hasFinalAnswerEvent);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }
}
