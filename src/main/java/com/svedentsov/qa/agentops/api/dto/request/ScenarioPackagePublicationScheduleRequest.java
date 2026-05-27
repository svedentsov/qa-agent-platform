package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;

@Builder
public record ScenarioPackagePublicationScheduleRequest(
        String targetEnvironment,
        String strategy,
        OffsetDateTime windowStart,
        OffsetDateTime windowEnd,
        Boolean notificationsEnabled,
        String actor,
        String expectedVersion,
        String idempotencyKey
) {
}
