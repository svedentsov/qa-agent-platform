package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Метаданные артефакта агентской среды без сырого содержимого наблюдения.
 */
public final record AgentRuntimeArtifactMetadataDetails(
        String capabilityName,
        String status,
        String artifactReason,
        int aggregateOutputCharsBefore,
        int aggregateOutputCharsAfter
) {

    public AgentRuntimeArtifactMetadataDetails {
        capabilityName = redactNullableText(capabilityName);
        status = redactNullableText(status);
        artifactReason = redactNullableText(artifactReason);
    }

    public static AgentRuntimeArtifactMetadataDetails from(
            AgentRuntimeObservation observation,
            String artifactReason,
            int aggregateOutputCharsBefore,
            int aggregateOutputCharsAfter
    ) {
        return new AgentRuntimeArtifactMetadataDetails(
                observation == null ? "" : observation.capabilityName(),
                observation == null || observation.status() == null ? "" : observation.status().name(),
                artifactReason,
                aggregateOutputCharsBefore,
                aggregateOutputCharsAfter
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("capabilityName", capabilityName);
        details.put("status", status);
        details.put("artifactReason", artifactReason);
        details.put("aggregateOutputCharsBefore", Math.max(0, aggregateOutputCharsBefore));
        details.put("aggregateOutputCharsAfter", Math.max(0, aggregateOutputCharsAfter));
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
