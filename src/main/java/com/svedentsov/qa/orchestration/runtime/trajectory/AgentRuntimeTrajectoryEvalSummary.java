package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Верхняя eval summary persisted trajectory artifact с прежней JSON-схемой v1.
 */
record AgentRuntimeTrajectoryEvalSummary(
        String status,
        int eventCount,
        String finalEvent,
        boolean containsError,
        boolean fallback,
        boolean pendingApproval,
        boolean recoverableFailure,
        String fixtureType,
        boolean replayReady,
        boolean failureFixture,
        boolean hasFinalAnswerEvent,
        String contextReferenceSetHash,
        int contextReferenceCount,
        boolean contextReferencesRawContentIncluded,
        Map<String, Object> agentVerificationEvidence,
        String evidenceFreshnessStatus,
        String evidenceStaleReason,
        boolean redacted
) {

    public AgentRuntimeTrajectoryEvalSummary {
        status = safeText(status);
        finalEvent = safeText(finalEvent);
        fixtureType = safeText(fixtureType);
        contextReferenceSetHash = safeText(contextReferenceSetHash);
        agentVerificationEvidence = safeMap(agentVerificationEvidence);
        evidenceFreshnessStatus = safeText(evidenceFreshnessStatus);
        evidenceStaleReason = safeText(evidenceStaleReason);
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schema", "agent-runtime-eval-summary-v1");
        result.put("status", status);
        result.put("eventCount", eventCount);
        result.put("finalEvent", finalEvent);
        result.put("containsError", containsError);
        result.put("fallback", fallback);
        result.put("pendingApproval", pendingApproval);
        result.put("recoverableFailure", recoverableFailure);
        result.put("fixtureType", fixtureType);
        result.put("replayReady", replayReady);
        result.put("failureFixture", failureFixture);
        result.put("hasFinalAnswerEvent", hasFinalAnswerEvent);
        result.put("contextReferenceSetHash", contextReferenceSetHash);
        result.put("contextReferenceCount", contextReferenceCount);
        result.put("contextReferencesRawContentIncluded", contextReferencesRawContentIncluded);
        result.put("agentVerificationEvidence", agentVerificationEvidence);
        result.put("evidenceFreshnessStatus", evidenceFreshnessStatus);
        result.put("evidenceStaleReason", evidenceStaleReason);
        result.put("redacted", redacted);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null
                ? null
                : AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(value));
    }
}
