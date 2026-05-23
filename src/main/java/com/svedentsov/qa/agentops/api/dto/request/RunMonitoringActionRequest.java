package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.Map;
import java.util.UUID;

@Builder
public record RunMonitoringActionRequest(
        UUID projectId,
        String action,
        String comment,
        String actorId,
        Map<String, Object> provenance,
        String createdBy
) {
}
