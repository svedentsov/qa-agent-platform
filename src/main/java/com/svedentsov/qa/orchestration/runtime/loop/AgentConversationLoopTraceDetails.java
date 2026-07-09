package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.*;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали финальных, резервных и approval-событий основного агентского цикла.
 */
final record AgentConversationLoopTraceDetails(
        Integer answerLength,
        Boolean controlledStop,
        String rationale,
        Boolean budgetExhausted,
        Boolean pendingApproval,
        String capabilityName,
        String approvalId,
        Boolean plannerRepairLeakSuppressed,
        Boolean timeout,
        Integer runtimeMaxDurationSeconds
) {

    public AgentConversationLoopTraceDetails {
        rationale = safeNullableText(rationale);
        capabilityName = safeNullableText(capabilityName);
        approvalId = safeNullableText(approvalId);
    }

    static AgentConversationLoopTraceDetails controlledStop(String answer, String rationale) {
        return new AgentConversationLoopTraceDetails(
                length(answer),
                true,
                safeText(rationale),
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails answer(String answer) {
        return new AgentConversationLoopTraceDetails(
                length(answer),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails budgetExhaustedAnswer(String answer) {
        return new AgentConversationLoopTraceDetails(
                length(answer),
                null,
                null,
                true,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails pendingApproval(String answer, AgentRuntimeObservation observation) {
        return new AgentConversationLoopTraceDetails(
                length(answer),
                null,
                null,
                null,
                true,
                observation == null ? "" : observation.capabilityName(),
                stringValue(observation == null ? null : observation.details().get("approvalId")),
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails plannerRepairLeakSuppressed(String answer) {
        return new AgentConversationLoopTraceDetails(
                length(answer),
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails timeout(int runtimeMaxDurationSeconds) {
        return new AgentConversationLoopTraceDetails(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                runtimeMaxDurationSeconds
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "answerLength", answerLength);
        putIfPresent(details, "controlledStop", controlledStop);
        putIfPresent(details, "rationale", rationale);
        putIfPresent(details, "budgetExhausted", budgetExhausted);
        putIfPresent(details, "pendingApproval", pendingApproval);
        putIfPresent(details, "capabilityName", capabilityName);
        putIfPresent(details, "approvalId", approvalId);
        putIfPresent(details, "plannerRepairLeakSuppressed", plannerRepairLeakSuppressed);
        putIfPresent(details, "timeout", timeout);
        putIfPresent(details, "runtimeMaxDurationSeconds", runtimeMaxDurationSeconds);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private static String safeNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static String stringValue(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null ? "" : AgentRuntimeRedactor.redactText(text);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }
}
