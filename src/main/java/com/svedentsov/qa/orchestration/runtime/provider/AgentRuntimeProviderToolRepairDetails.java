package com.svedentsov.qa.orchestration.runtime.provider;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированные детали для сигналов восстановления адаптера нативных вызовов инструментов провайдера.
 */
public record AgentRuntimeProviderToolRepairDetails(
        String repairCode,
        String nodeType,
        Integer toolCallCount,
        String providerToolCallId,
        String providerToolName,
        String argumentEncoding,
        Integer argumentLength,
        String argumentNodeType,
        Boolean argumentsRedacted,
        String decisionType,
        List<String> allowedTypes
) {

    public AgentRuntimeProviderToolRepairDetails {
        repairCode = redactNullableText(repairCode);
        nodeType = redactNullableText(nodeType);
        providerToolCallId = redactNullableText(providerToolCallId);
        providerToolName = redactNullableText(providerToolName);
        argumentEncoding = redactNullableText(argumentEncoding);
        argumentNodeType = redactNullableText(argumentNodeType);
        decisionType = redactNullableText(decisionType);
        allowedTypes = redactNullableList(allowedTypes);
    }

    public static AgentRuntimeProviderToolRepairDetails toolCallsArrayRequired(String nodeType) {
        return new AgentRuntimeProviderToolRepairDetails(
                "PROVIDER_TOOL_CALLS_ARRAY_REQUIRED",
                nodeType,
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

    public static AgentRuntimeProviderToolRepairDetails toolCallRequired() {
        return new AgentRuntimeProviderToolRepairDetails(
                "PROVIDER_TOOL_CALL_REQUIRED",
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

    public static AgentRuntimeProviderToolRepairDetails singleToolCallRequired(int toolCallCount) {
        return new AgentRuntimeProviderToolRepairDetails(
                "PROVIDER_SINGLE_TOOL_CALL_REQUIRED",
                null,
                toolCallCount,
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

    public static AgentRuntimeProviderToolRepairDetails providerToolMetadata(
            String repairCode,
            String providerToolCallId,
            String providerToolName,
            List<String> allowedTypes
    ) {
        return new AgentRuntimeProviderToolRepairDetails(
                repairCode,
                null,
                null,
                providerToolCallId,
                providerToolName,
                null,
                null,
                null,
                null,
                null,
                allowedTypes
        );
    }

    public static AgentRuntimeProviderToolRepairDetails invalidArguments(
            String providerToolCallId,
            String providerToolName,
            int argumentLength
    ) {
        return new AgentRuntimeProviderToolRepairDetails(
                "PROVIDER_TOOL_CALL_ARGUMENTS_INVALID",
                null,
                null,
                providerToolCallId,
                providerToolName,
                "string",
                argumentLength,
                null,
                true,
                null,
                null
        );
    }

    public static AgentRuntimeProviderToolRepairDetails argumentsObjectRequired(
            String providerToolCallId,
            String providerToolName,
            String argumentNodeType
    ) {
        return new AgentRuntimeProviderToolRepairDetails(
                "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED",
                null,
                null,
                providerToolCallId,
                providerToolName,
                null,
                null,
                argumentNodeType,
                true,
                null,
                null
        );
    }

    public static AgentRuntimeProviderToolRepairDetails unknownDecisionType(String rawType, List<String> allowedTypes) {
        return new AgentRuntimeProviderToolRepairDetails(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                rawType == null ? "" : rawType,
                allowedTypes
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "repairCode", repairCode);
        putIfPresent(details, "nodeType", nodeType);
        putIfPresent(details, "toolCallCount", toolCallCount);
        putIfPresent(details, "providerToolCallId", providerToolCallId);
        putIfPresent(details, "providerToolName", providerToolName);
        putIfPresent(details, "argumentEncoding", argumentEncoding);
        putIfPresent(details, "argumentLength", argumentLength);
        putIfPresent(details, "argumentNodeType", argumentNodeType);
        putIfPresent(details, "argumentsRedacted", argumentsRedacted);
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "allowedTypes", allowedTypes);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static List<String> redactNullableList(List<String> values) {
        return values == null ? null : values.stream()
                .map(AgentRuntimeProviderToolRepairDetails::redactNullableText)
                .toList();
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
