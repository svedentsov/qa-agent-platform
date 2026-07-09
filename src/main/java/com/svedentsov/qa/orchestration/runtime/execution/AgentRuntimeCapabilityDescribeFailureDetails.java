package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали отказов при описании возможности.
 */
public record AgentRuntimeCapabilityDescribeFailureDetails(
        String decisionType,
        String requestedCapability,
        Boolean scopeDenied,
        Boolean workerOnly,
        Boolean hiddenFromNormalChat,
        String requiredCapabilityProfile,
        String currentCapabilityProfile
) {

    public AgentRuntimeCapabilityDescribeFailureDetails {
        decisionType = redactNullableText(decisionType);
        requestedCapability = redactNullableText(requestedCapability);
        requiredCapabilityProfile = redactNullableText(requiredCapabilityProfile);
        currentCapabilityProfile = redactNullableText(currentCapabilityProfile);
    }

    public static AgentRuntimeCapabilityDescribeFailureDetails missingTarget() {
        return new AgentRuntimeCapabilityDescribeFailureDetails(
                "CAPABILITY_DESCRIBE",
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AgentRuntimeCapabilityDescribeFailureDetails workerOnly(String target, CapabilityProfile currentProfile) {
        return new AgentRuntimeCapabilityDescribeFailureDetails(
                null,
                target,
                true,
                true,
                true,
                CapabilityProfile.TASK_WORKER.name(),
                (currentProfile == null ? CapabilityProfile.AGENT : currentProfile).name()
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "decisionType", decisionType);
        putIfPresent(details, "requestedCapability", requestedCapability);
        putIfPresent(details, "scopeDenied", scopeDenied);
        putIfPresent(details, "workerOnly", workerOnly);
        putIfPresent(details, "hiddenFromNormalChat", hiddenFromNormalChat);
        putIfPresent(details, "requiredCapabilityProfile", requiredCapabilityProfile);
        putIfPresent(details, "currentCapabilityProfile", currentCapabilityProfile);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
