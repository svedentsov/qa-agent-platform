package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированные детали возможностей предложения изменений {@code MEMORY_PROPOSE} и {@code SKILL_UPDATE_PROPOSE}.
 */
public record AgentRuntimeUpdateProposalDetails(
        String decisionType,
        String proposalId,
        String proposalType,
        String status,
        String targetRef,
        String sessionId,
        Boolean memoryWriteRefused,
        String reason,
        Boolean payloadRedacted,
        Boolean detailsRedacted,
        List<String> argumentKeys,
        String errorType
) {

    public AgentRuntimeUpdateProposalDetails {
        decisionType = redactNullable(decisionType);
        proposalId = redactNullable(proposalId);
        proposalType = redactNullable(proposalType);
        status = redactNullable(status);
        targetRef = redactNullable(targetRef);
        sessionId = redactNullable(sessionId);
        reason = redactNullable(reason);
        argumentKeys = argumentKeys == null
                ? null
                : argumentKeys.stream()
                        .map(AgentRuntimeRedactor::redactText)
                        .toList();
        errorType = redactNullable(errorType);
    }

    public static AgentRuntimeUpdateProposalDetails serviceUnavailable(String decisionType) {
        return new AgentRuntimeUpdateProposalDetails(
                decisionType,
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

    public static AgentRuntimeUpdateProposalDetails transientMemoryCandidate(Map<String, Object> payload) {
        return new AgentRuntimeUpdateProposalDetails(
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                "transient_todo",
                true,
                null,
                argumentKeys(payload),
                null
        );
    }

    public static AgentRuntimeUpdateProposalDetails request(String decisionType, Map<String, Object> payload) {
        return new AgentRuntimeUpdateProposalDetails(
                decisionType,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                null,
                argumentKeys(payload),
                null
        );
    }

    public static AgentRuntimeUpdateProposalDetails created(AgentRuntimeUpdateProposal proposal) {
        return new AgentRuntimeUpdateProposalDetails(
                null,
                proposal == null || proposal.getId() == null ? null : proposal.getId().toString(),
                proposal == null ? null : proposal.getProposalType(),
                proposal == null ? null : proposal.getStatus(),
                proposal == null ? null : proposal.getTargetRef(),
                proposal == null || proposal.getSessionId() == null ? null : proposal.getSessionId().toString(),
                null,
                null,
                true,
                proposal == null ? null : true,
                null,
                null
        );
    }

    public static AgentRuntimeUpdateProposalDetails creationError(Throwable error) {
        return new AgentRuntimeUpdateProposalDetails(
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
                null,
                error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName()
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "proposalId", proposalId);
        putIfPresent(details, "proposalType", proposalType);
        putIfPresent(details, "status", status);
        putIfPresent(details, "targetRef", targetRef);
        putIfPresent(details, "sessionId", sessionId);
        putIfPresent(details, "memoryWriteRefused", memoryWriteRefused);
        putIfPresent(details, "reason", reason);
        putIfPresent(details, "payloadRedacted", payloadRedacted);
        putIfPresent(details, "detailsRedacted", detailsRedacted);
        putIfPresent(details, "argumentKeys", argumentKeys);
        putIfPresent(details, "errorType", errorType);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static List<String> argumentKeys(Map<String, Object> payload) {
        return payload == null ? List.of() : payload.keySet().stream().sorted().toList();
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullable(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
