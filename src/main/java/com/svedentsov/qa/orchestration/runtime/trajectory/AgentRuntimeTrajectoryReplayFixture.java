package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Верхний replay fixture persisted trajectory artifact с прежней JSON-схемой v1.
 */
record AgentRuntimeTrajectoryReplayFixture(
        String fixtureType,
        boolean replayReady,
        String sessionId,
        String userMessageId,
        String assistantMessageId,
        String taskId,
        String interactionMode,
        String status,
        String expectedStatus,
        List<String> eventNames,
        String finalEvent,
        String expectedFinalEvent,
        int expectedEventCount,
        Map<String, Object> failureSignals,
        List<Map<String, Object>> regressionAssertions,
        String userContentHash,
        String assistantContentHash,
        int userContentLength,
        int assistantContentLength,
        boolean contentStored,
        Map<String, Object> contextReferences,
        String contextReferenceSetHash,
        int contextReferenceCount,
        boolean contextReferencesRawContentIncluded,
        Map<String, Object> agentVerificationEvidence,
        String redaction
) {

    public AgentRuntimeTrajectoryReplayFixture {
        fixtureType = safeText(fixtureType);
        sessionId = safeText(sessionId);
        userMessageId = safeText(userMessageId);
        assistantMessageId = safeText(assistantMessageId);
        taskId = safeText(taskId);
        interactionMode = safeText(interactionMode);
        status = safeText(status);
        expectedStatus = safeText(expectedStatus);
        eventNames = safeTextList(eventNames);
        finalEvent = safeText(finalEvent);
        expectedFinalEvent = safeText(expectedFinalEvent);
        failureSignals = safeMap(failureSignals);
        regressionAssertions = safeMapList(regressionAssertions);
        userContentHash = safeText(userContentHash);
        assistantContentHash = safeText(assistantContentHash);
        contextReferences = safeMap(contextReferences);
        contextReferenceSetHash = safeText(contextReferenceSetHash);
        agentVerificationEvidence = safeMap(agentVerificationEvidence);
        redaction = safeText(redaction);
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schema", "agent-runtime-trajectory-v1");
        result.put("fixtureType", fixtureType);
        result.put("replayReady", replayReady);
        result.put("sessionId", sessionId);
        result.put("userMessageId", userMessageId);
        result.put("assistantMessageId", assistantMessageId);
        result.put("taskId", taskId);
        result.put("interactionMode", interactionMode);
        result.put("status", status);
        result.put("expectedStatus", expectedStatus);
        result.put("eventNames", eventNames);
        result.put("finalEvent", finalEvent);
        result.put("expectedFinalEvent", expectedFinalEvent);
        result.put("expectedEventCount", expectedEventCount);
        result.put("failureSignals", failureSignals);
        result.put("regressionAssertions", regressionAssertions);
        result.put("userContentHash", userContentHash);
        result.put("assistantContentHash", assistantContentHash);
        result.put("userContentLength", userContentLength);
        result.put("assistantContentLength", assistantContentLength);
        result.put("contentStored", contentStored);
        result.put("contextReferences", contextReferences);
        result.put("contextReferenceSetHash", contextReferenceSetHash);
        result.put("contextReferenceCount", contextReferenceCount);
        result.put("contextReferencesRawContentIncluded", contextReferencesRawContentIncluded);
        result.put("agentVerificationEvidence", agentVerificationEvidence);
        result.put("redaction", redaction);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static List<String> safeTextList(List<String> values) {
        return values == null
                ? null
                : values.stream()
                        .map(AgentRuntimeTrajectoryReplayFixture::safeText)
                        .toList();
    }

    private static List<Map<String, Object>> safeMapList(List<Map<String, Object>> values) {
        return values == null
                ? null
                : values.stream()
                        .map(AgentRuntimeTrajectoryReplayFixture::safeMap)
                        .toList();
    }

    private static Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null
                ? null
                : AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(value));
    }
}
