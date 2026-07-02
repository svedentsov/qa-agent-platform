package com.svedentsov.qa.orchestration.runtime;

import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированные метаданные для устойчивого дескриптора фоновой дочерней задачи.
 */
record AgentBackgroundDelegationMetadataDetails(
        int delegationDepth,
        boolean approvalSatisfied,
        int inputRefCount,
        int subtaskLength,
        @Nullable UUID sessionId,
        @Nullable String approvalId
) {

    AgentBackgroundDelegationMetadataDetails {
        delegationDepth = Math.max(0, delegationDepth);
        inputRefCount = Math.max(0, inputRefCount);
        subtaskLength = Math.max(0, subtaskLength);
        approvalId = redactNullableText(approvalId);
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("background", true);
        metadata.put("reentryExpected", true);
        metadata.put("delegationDepth", delegationDepth);
        metadata.put("approvalSatisfied", approvalSatisfied);
        metadata.put("inputRefCount", inputRefCount);
        metadata.put("subtaskLength", subtaskLength);
        metadata.put("notificationPolicy", "append_late_result_to_parent_chat");
        metadata.put("rawPromptIncluded", false);
        if (sessionId != null) {
            metadata.put("sessionId", sessionId.toString());
        }
        if (approvalId != null && !approvalId.isBlank()) {
            metadata.put("approvalId", approvalId);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(metadata);
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
