package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsAuditEventResponse(
        UUID id,
        UUID projectId,
        String entityType,
        UUID entityId,
        String action,
        String actor,
        Map<String, Object> details,
        OffsetDateTime createdAt
) {
}
