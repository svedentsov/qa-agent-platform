package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentApprovalModeSafety;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированные метаданные, которыми плановый профиль безопасности описывает свои ограничения.
 */
record ScheduledAgentSafetyMetadata(
        String scheduledSafetyProfile,
        boolean selfSchedulingToolsetEnabled,
        String cronApprovalMode,
        Map<String, Object> approvalModeSafety,
        boolean promptInjectionScan,
        boolean rawPromptIncluded
) {

    private static final String DEFAULT_PROFILE = "default";
    private static final String MANUAL_APPROVAL_MODE = "manual";

    ScheduledAgentSafetyMetadata {
        scheduledSafetyProfile = safeText(scheduledSafetyProfile);
        cronApprovalMode = safeText(cronApprovalMode);
        approvalModeSafety = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(approvalModeSafety)
        );
    }

    static ScheduledAgentSafetyMetadata defaults(AgentApprovalModeSafety approvalModeSafety) {
        return new ScheduledAgentSafetyMetadata(
                DEFAULT_PROFILE,
                false,
                MANUAL_APPROVAL_MODE,
                approvalModeSafety == null ? Map.of() : approvalModeSafety.trace(MANUAL_APPROVAL_MODE),
                true,
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("scheduledSafetyProfile", scheduledSafetyProfile);
        metadata.put("selfSchedulingToolsetEnabled", selfSchedulingToolsetEnabled);
        metadata.put("cronApprovalMode", cronApprovalMode);
        metadata.put("approvalModeSafety", approvalModeSafety);
        metadata.put("promptInjectionScan", promptInjectionScan);
        metadata.put("rawPromptIncluded", rawPromptIncluded);
        return AgentRuntimeRedactor.redactNullableMap(metadata);
    }

    Map<String, Object> blockedDetails(List<String> matchedReasonCodes) {
        Map<String, Object> details = new LinkedHashMap<>(toMap());
        details.put("scheduledSafetyBlocked", true);
        details.put("promptInjectionScan", promptInjectionScan);
        details.put("matchedReasonCodes", safeReasonCodes(matchedReasonCodes));
        details.put("rawPromptIncluded", false);
        return AgentRuntimeRedactor.redactNullableMap(details);
    }

    private static List<String> safeReasonCodes(List<String> matchedReasonCodes) {
        if (matchedReasonCodes == null || matchedReasonCodes.isEmpty()) {
            return List.of();
        }
        List<String> safe = new ArrayList<>();
        matchedReasonCodes.forEach(reason -> safe.add(safeText(reason)));
        return List.copyOf(safe);
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }
}
