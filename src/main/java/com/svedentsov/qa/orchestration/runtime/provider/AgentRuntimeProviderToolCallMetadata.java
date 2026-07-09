package com.svedentsov.qa.orchestration.runtime.provider;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Метаданные нативного вызова инструмента провайдера, переносимые в трассу и сообщение инструмента.
 */
public record AgentRuntimeProviderToolCallMetadata(
        boolean providerNativeToolCall,
        String providerToolCallId,
        String providerToolName,
        String providerResponseId,
        String providerResponseItemId
) {

    public static final String PROVIDER_NATIVE_TOOL_CALL = "providerNativeToolCall";
    public static final String PROVIDER_TOOL_CALL_ID = "providerToolCallId";
    public static final String PROVIDER_TOOL_NAME = "providerToolName";
    public static final String PROVIDER_RESPONSE_ID = "providerResponseId";
    public static final String PROVIDER_RESPONSE_ITEM_ID = "providerResponseItemId";
    public static final String MESSAGE_TOOL_CALL_ID = "tool_call_id";

    public AgentRuntimeProviderToolCallMetadata {
        providerToolCallId = safe(providerToolCallId);
        providerToolName = safe(providerToolName);
        providerResponseId = safe(providerResponseId);
        providerResponseItemId = safe(providerResponseItemId);
    }

    public static AgentRuntimeProviderToolCallMetadata from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeProviderToolCallMetadata(
                arguments.booleanValue(PROVIDER_NATIVE_TOOL_CALL),
                arguments.stringValue(PROVIDER_TOOL_CALL_ID),
                arguments.stringValue(PROVIDER_TOOL_NAME),
                arguments.stringValue(PROVIDER_RESPONSE_ID),
                arguments.stringValue(PROVIDER_RESPONSE_ITEM_ID)
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        if (providerNativeToolCall) {
            details.put(PROVIDER_NATIVE_TOOL_CALL, true);
        }
        putIfHasText(details, PROVIDER_TOOL_CALL_ID, providerToolCallId);
        putIfHasText(details, PROVIDER_TOOL_NAME, providerToolName);
        putIfHasText(details, PROVIDER_RESPONSE_ID, providerResponseId);
        putIfHasText(details, PROVIDER_RESPONSE_ITEM_ID, providerResponseItemId);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfHasText(Map<String, Object> details, String key, String value) {
        if (value != null && !value.isBlank()) {
            details.put(key, value);
        }
    }

    private static String safe(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

}
