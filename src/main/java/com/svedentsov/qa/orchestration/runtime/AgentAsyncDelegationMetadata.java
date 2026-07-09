package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Async Delegation Metadata, передаваемый внутри контура agent runtime.
 */
record AgentAsyncDelegationMetadata(
        UUID sessionId,
        boolean rawPromptIncluded,
        boolean durableStorage
) {
    static final String SESSION_ID = "sessionId";
    static final String RAW_PROMPT_INCLUDED = "rawPromptIncluded";
    static final String DURABLE_STORAGE = "durableStorage";

    AgentAsyncDelegationMetadata {
        rawPromptIncluded = false;
        durableStorage = true;
    }

    static AgentAsyncDelegationMetadata from(Map<String, Object> metadata) {
        return new AgentAsyncDelegationMetadata(sessionId(metadata), false, true);
    }

    static AgentAsyncDelegationMetadata durableAudit(UUID sessionId) {
        return new AgentAsyncDelegationMetadata(sessionId, false, true);
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        if (sessionId != null) {
            result.put(SESSION_ID, sessionId);
        }
        result.put(RAW_PROMPT_INCLUDED, rawPromptIncluded);
        result.put(DURABLE_STORAGE, durableStorage);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static UUID sessionId(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(metadata.get(SESSION_ID));
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
