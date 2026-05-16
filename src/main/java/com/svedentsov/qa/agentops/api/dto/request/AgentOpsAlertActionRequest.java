package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record AgentOpsAlertActionRequest(
        UUID projectId,
        String actor,
        String comment,
        String assignee,
        OffsetDateTime snoozeUntil
) {
}
