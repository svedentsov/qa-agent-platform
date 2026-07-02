package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Метаданные артефакта агентской среды без сырого содержимого наблюдения.
 */
final record AgentRuntimeArtifactMetadataDetails(
        String capabilityName,
        String status,
        String artifactReason,
        int aggregateOutputCharsBefore,
        int aggregateOutputCharsAfter
) {

    AgentRuntimeArtifactMetadataDetails {
        capabilityName = redactNullableText(capabilityName);
        status = redactNullableText(status);
        artifactReason = redactNullableText(artifactReason);
    }

    static AgentRuntimeArtifactMetadataDetails from(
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

    Map<String, Object> toMap() {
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
