package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Stable keyset coordinate in the legacy IAM Audit stream. */
public record IamAuditBackfillPosition(Instant occurredAt, UUID eventId) {

    public IamAuditBackfillPosition {
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(eventId, "eventId");
    }
}
