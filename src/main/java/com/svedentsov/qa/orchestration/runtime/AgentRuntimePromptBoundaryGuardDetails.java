package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали отказа разрушительно менять границу промпта/сессии активного хода.
 */
record AgentRuntimePromptBoundaryGuardDetails(
        Integer answerLength,
        Integer requestLength,
        AgentRuntimePromptBoundaryPolicy policy,
        boolean decisionDetails,
        boolean observationDetails
) {

    static AgentRuntimePromptBoundaryGuardDetails decision() {
        return new AgentRuntimePromptBoundaryGuardDetails(null, null, null, true, false);
    }

    static AgentRuntimePromptBoundaryGuardDetails observation(AgentRuntimeState state, AgentRuntimePromptBoundaryPolicy policy) {
        return new AgentRuntimePromptBoundaryGuardDetails(null, requestLength(state), policy, false, true);
    }

    static AgentRuntimePromptBoundaryGuardDetails finalAnswer(String answer) {
        return new AgentRuntimePromptBoundaryGuardDetails(answer == null ? 0 : answer.length(), null, null, false, false);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        if (decisionDetails) {
            details.put("type", AgentRuntimeDecisionType.FINAL_ANSWER.name());
        }
        putIfPresent(details, "answerLength", answerLength);
        details.put("promptBoundaryGuard", true);
        details.put("destructiveRewriteBlocked", true);
        details.put("promptCacheInvalidated", false);
        if (decisionDetails || observationDetails) {
            details.put("payloadRedacted", true);
        }
        if (observationDetails) {
            details.put("historyRewritten", false);
            details.put("memorySnapshotMutated", false);
            details.put("skillIndexMutated", false);
            details.put("systemPromptMutated", false);
            details.put("appendOnlyTrace", true);
            details.put("allowedMutation", AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY);
            details.put("requestLength", requestLength);
            if (policy != null) {
                details.put("boundaryId", safeText(policy.boundaryId()));
                details.put("immutableRuntimeSurfaces", safeValue("immutableRuntimeSurfaces", policy.immutableRuntimeSurfaces()));
                details.put("mutableTurnSurfaces", safeValue("mutableTurnSurfaces", policy.mutableTurnSurfaces()));
            }
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static int requestLength(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? "" : state.request().query();
        return query == null ? 0 : query.length();
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private static Object safeValue(String key, Object value) {
        return value == null ? null : AgentRuntimeRedactor.redactValue(key, value);
    }
}
