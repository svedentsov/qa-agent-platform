package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированные метаданные надежности планового запуска агентской среды.
 */
record ScheduledAgentRuntimeReliabilityMetadata(
        long scheduledClaimTtlMs,
        boolean scheduledHeartbeatEnabled,
        Instant scheduledHeartbeatAt,
        Instant scheduledClaimExpiresAt,
        UUID scheduledDuplicateLockRunId,
        long scheduledCatchupGraceMs,
        String scheduledCatchupPolicy,
        ScheduledAgentRuntimeOutputRetention scheduledOutputRetention,
        UUID runtimeRunId
) {

    ScheduledAgentRuntimeReliabilityMetadata {
        scheduledCatchupPolicy = safeText(scheduledCatchupPolicy);
        scheduledOutputRetention = scheduledOutputRetention == null
                ? ScheduledAgentRuntimeOutputRetention.redacted(0)
                : scheduledOutputRetention;
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("scheduledClaimTtlMs", scheduledClaimTtlMs);
        metadata.put("scheduledHeartbeatEnabled", scheduledHeartbeatEnabled);
        metadata.put("scheduledHeartbeatAt", scheduledHeartbeatAt == null ? null : scheduledHeartbeatAt.toString());
        metadata.put("scheduledClaimExpiresAt", scheduledClaimExpiresAt == null ? null : scheduledClaimExpiresAt.toString());
        metadata.put("scheduledDuplicateLockRunId", scheduledDuplicateLockRunId == null ? null : scheduledDuplicateLockRunId.toString());
        metadata.put("scheduledCatchupGraceMs", scheduledCatchupGraceMs);
        metadata.put("scheduledCatchupPolicy", scheduledCatchupPolicy);
        metadata.put("scheduledOutputRetention", scheduledOutputRetention.toMap());
        metadata.put("runtimeRunId", runtimeRunId == null ? null : runtimeRunId.toString());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }

    private static String safeText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
