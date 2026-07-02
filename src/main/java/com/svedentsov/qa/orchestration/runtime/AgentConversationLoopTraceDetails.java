package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали финальных событий, резервных событий и событий предложения изменения в трассе основного агентского цикла.
 */
final record AgentConversationLoopTraceDetails(
        String type,
        Integer answerLength,
        Boolean workflowFallbackSkipped,
        String rationale,
        Boolean budgetExhausted,
        Boolean pendingApproval,
        String capabilityName,
        String approvalId,
        Boolean directAnswer,
        Boolean deterministicDirectAnswer,
        String source,
        Boolean pendingRuntimeUpdateProposal,
        String proposalId,
        Boolean plannerRepairLeakSuppressed,
        Boolean timeout,
        Integer runtimeMaxDurationSeconds
) {

    public AgentConversationLoopTraceDetails {
        type = safeNullableText(type);
        rationale = safeNullableText(rationale);
        capabilityName = safeNullableText(capabilityName);
        approvalId = safeNullableText(approvalId);
        source = safeNullableText(source);
        proposalId = safeNullableText(proposalId);
    }

    static AgentConversationLoopTraceDetails controlledFallback(String answer, String rationale) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                true,
                safeText(rationale),
                null,
                null,
                null,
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

    static AgentConversationLoopTraceDetails fallbackToWorkflow(String rationale) {
        return new AgentConversationLoopTraceDetails(
                null,
                null,
                null,
                safeText(rationale),
                null,
                null,
                null,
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

    static AgentConversationLoopTraceDetails answer(String answer) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                null,
                null,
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
                null,
                length(answer),
                null,
                null,
                true,
                null,
                null,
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

    static AgentConversationLoopTraceDetails budgetExhaustedFallback() {
        return new AgentConversationLoopTraceDetails(
                null,
                null,
                null,
                null,
                true,
                null,
                null,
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

    static AgentConversationLoopTraceDetails pendingApproval(String answer, AgentRuntimeObservation observation) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                true,
                observation == null ? "" : observation.capabilityName(),
                stringValue(observation == null ? null : observation.details().get("approvalId")),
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

    static AgentConversationLoopTraceDetails directDecision() {
        return new AgentConversationLoopTraceDetails(
                AgentRuntimeDecisionType.FINAL_ANSWER.name(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails directFinalAnswer(String answer) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails deterministicDecision(String source) {
        return new AgentConversationLoopTraceDetails(
                AgentRuntimeDecisionType.FINAL_ANSWER.name(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                true,
                source,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails deterministicFinalAnswer(String answer, String source) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                true,
                source,
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails runtimeUpdateProposal(String answer, AgentRuntimeObservation observation) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                null,
                observation == null ? "" : observation.capabilityName(),
                null,
                null,
                null,
                null,
                true,
                stringValue(observation == null ? null : observation.details().get("proposalId")),
                null,
                null,
                null
        );
    }

    static AgentConversationLoopTraceDetails plannerRepairLeakSuppressed(String answer) {
        return new AgentConversationLoopTraceDetails(
                null,
                length(answer),
                null,
                null,
                null,
                null,
                null,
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
        putIfPresent(details, "type", type);
        putIfPresent(details, "answerLength", answerLength);
        putIfPresent(details, "workflowFallbackSkipped", workflowFallbackSkipped);
        putIfPresent(details, "rationale", rationale);
        putIfPresent(details, "budgetExhausted", budgetExhausted);
        putIfPresent(details, "pendingApproval", pendingApproval);
        putIfPresent(details, "capabilityName", capabilityName);
        putIfPresent(details, "approvalId", approvalId);
        putIfPresent(details, "directAnswer", directAnswer);
        putIfPresent(details, "deterministicDirectAnswer", deterministicDirectAnswer);
        putIfPresent(details, "source", source);
        putIfPresent(details, "pendingRuntimeUpdateProposal", pendingRuntimeUpdateProposal);
        putIfPresent(details, "proposalId", proposalId);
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
