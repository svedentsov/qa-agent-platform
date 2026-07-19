package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Read-only projection of the legacy append-only IAM audit table. */
public record IamLegacyAuditRow(
        UUID id,
        Instant occurredAt,
        String eventType,
        String outcome,
        UUID actorUserId,
        String actorUsername,
        String actorType,
        String targetType,
        UUID targetId,
        String correlationId,
        String remoteAddress,
        Map<String, Object> metadata
) {

    public IamLegacyAuditRow {
        metadata = Collections.unmodifiableMap(new LinkedHashMap<>(metadata == null ? Map.of() : metadata));
    }

    public IamAuditBackfillPosition position() {
        return new IamAuditBackfillPosition(occurredAt, id);
    }
}
