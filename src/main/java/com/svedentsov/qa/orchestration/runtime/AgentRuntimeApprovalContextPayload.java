package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;

import java.util.Map;

/**
 * Единая оболочка чтения над сохраненным JSON-контекстом подтверждения в агентской среде.
 *
 * <p>Сам контракт остается основанным на {@code Map}, потому хранится в {@code pending_approvals.context},
 * но чтение JSON, неизменяемое копирование с поддержкой {@code null} и проверка источника больше не должны
 * дублироваться в сервисах подтверждений.</p>
 */
public record AgentRuntimeApprovalContextPayload(Map<String, Object> values) {

    private static final ObjectMapper DEFAULT_OBJECT_MAPPER = new ObjectMapper();

    public AgentRuntimeApprovalContextPayload {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    public static AgentRuntimeApprovalContextPayload empty() {
        return new AgentRuntimeApprovalContextPayload(Map.of());
    }

    public static AgentRuntimeApprovalContextPayload parse(PendingApproval approval) throws JsonProcessingException {
        return parse(approval, DEFAULT_OBJECT_MAPPER);
    }

    public static AgentRuntimeApprovalContextPayload parse(
            PendingApproval approval,
            ObjectMapper objectMapper
    ) throws JsonProcessingException {
        String raw = approval == null ? null : approval.getContext();
        if (raw == null || raw.isBlank()) {
            return empty();
        }
        ObjectMapper mapper = objectMapper == null ? DEFAULT_OBJECT_MAPPER : objectMapper;
        Map<String, Object> parsed = AgentRuntimeJsonObjectPayload.parseOrEmpty(raw, mapper);
        return new AgentRuntimeApprovalContextPayload(parsed);
    }

    public static AgentRuntimeApprovalContextPayload lenient(PendingApproval approval) {
        return lenient(approval, DEFAULT_OBJECT_MAPPER);
    }

    public static AgentRuntimeApprovalContextPayload lenient(
            PendingApproval approval,
            ObjectMapper objectMapper
    ) {
        try {
            return parse(approval, objectMapper);
        } catch (JsonProcessingException error) {
            return empty();
        }
    }

    public boolean agentRuntimeSource() {
        return "agent-runtime".equals(values.get("source"));
    }

    public Map<String, Object> mapValue(String key) {
        Object value = values.get(key);
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeImmutableMaps.copyStringKeys(raw));
    }
}
