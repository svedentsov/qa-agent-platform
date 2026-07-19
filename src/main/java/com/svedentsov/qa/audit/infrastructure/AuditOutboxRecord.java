package com.svedentsov.qa.audit.infrastructure;

import java.util.UUID;

public record AuditOutboxRecord(
        UUID outboxId,
        UUID eventId,
        String eventType,
        String payloadJson,
        int attemptCount,
        UUID claimToken
) {
}
