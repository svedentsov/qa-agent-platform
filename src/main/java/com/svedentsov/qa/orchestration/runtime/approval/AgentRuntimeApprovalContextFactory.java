package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.Map;
import java.util.UUID;

/**
 * Формирует JSON-контекст подтверждения побочного эффекта агентской среды.
 */
final class AgentRuntimeApprovalContextFactory {

    private final ObjectMapper objectMapper;

    AgentRuntimeApprovalContextFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    String contextJson(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        Map<String, Object> context = new AgentRuntimeApprovalPendingContextPayload(
                capability,
                decision,
                state,
                taskId
        ).toMap();
        try {
            return objectMapper.writeValueAsString(AgentRuntimeRedactor.redactMap(context));
        } catch (JsonProcessingException error) {
            return "{\"source\":\"agent-runtime\",\"sideEffectBlocked\":true,\"serializationError\":\""
                    + error.getClass().getSimpleName()
                    + "\"}";
        }
    }

}
