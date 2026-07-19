package com.svedentsov.qa.iam.infrastructure;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record IamAuditEvent(
        Instant occurredAt,
        String eventType,
        String outcome,
        UUID actorUserId,
        String actorUsername,
        String actorType,
        String targetType,
        UUID targetId,
        String targetIdentifier,
        String reason,
        String correlationId,
        String remoteAddress,
        Map<String, Object> metadata
) {
}
