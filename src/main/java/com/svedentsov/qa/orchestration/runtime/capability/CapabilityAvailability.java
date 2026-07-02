package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.time.Instant;
import java.util.Map;

/**
 * Результат проверки доступности возможности перед показом планировщику или выполнением.
 */
public record CapabilityAvailability(
        CapabilityAvailabilityStatus status,
        String reason,
        String requiredIntegration,
        Instant checkedAt,
        Map<String, Object> metadata
) {

    public CapabilityAvailability {
        status = status == null ? CapabilityAvailabilityStatus.UNAVAILABLE : status;
        reason = normalize(reason);
        requiredIntegration = normalize(requiredIntegration);
        checkedAt = checkedAt == null ? Instant.now() : checkedAt;
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }

    public static CapabilityAvailability available() {
        return new CapabilityAvailability(CapabilityAvailabilityStatus.AVAILABLE, null, null, Instant.now(), Map.of());
    }

    public static CapabilityAvailability unavailable(String reason) {
        return new CapabilityAvailability(CapabilityAvailabilityStatus.UNAVAILABLE, reason, null, Instant.now(), Map.of());
    }

    public static CapabilityAvailability requiresConfiguration(String integration, String reason) {
        return new CapabilityAvailability(CapabilityAvailabilityStatus.REQUIRES_CONFIGURATION, reason, integration, Instant.now(), Map.of());
    }

    public static CapabilityAvailability forbidden(String reason) {
        return new CapabilityAvailability(CapabilityAvailabilityStatus.FORBIDDEN, reason, null, Instant.now(), Map.of());
    }

    public boolean isAvailable() {
        return status == CapabilityAvailabilityStatus.AVAILABLE;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
