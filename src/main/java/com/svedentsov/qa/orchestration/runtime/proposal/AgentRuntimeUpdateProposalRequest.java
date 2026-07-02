package com.svedentsov.qa.orchestration.runtime.proposal;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Map;
import java.util.UUID;

/**
 * Запрос на создание предложения изменений от исполнителя агентской среды.
 *
 * <p>DTO переносит сводку, обоснование, очищенную полезную нагрузку, детали и изоляционный контур из слоя выполнения
 * в сервис хранения, не выполняя само предлагаемое изменение.</p>
 */
public record AgentRuntimeUpdateProposalRequest(
        AgentRuntimeUpdateProposalType proposalType,
        UUID sessionId,
        UUID sourceExecutionId,
        String sourceAgent,
        String targetRef,
        String summary,
        String rationale,
        Map<String, Object> payload,
        Map<String, Object> details,
        AgentRuntimeIsolationEnvelope isolationEnvelope
) {

    public AgentRuntimeUpdateProposalRequest {
        payload = AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
        details = AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    public static AgentRuntimeUpdateProposalRequest validated(AgentRuntimeUpdateProposalRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Нужно указать тип предложения");
        }
        return request.validated();
    }

    public AgentRuntimeUpdateProposalRequest validated() {
        if (proposalType == null) {
            throw new IllegalArgumentException("Нужно указать тип предложения");
        }
        return new AgentRuntimeUpdateProposalRequest(
                proposalType,
                sessionId,
                sourceExecutionId,
                sourceAgent,
                targetRef,
                requiredSummary(),
                rationale,
                payload,
                details,
                isolationEnvelope
        );
    }

    private String requiredSummary() {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("Нужно указать сводку предложения");
        }
        return summary.trim();
    }
}
