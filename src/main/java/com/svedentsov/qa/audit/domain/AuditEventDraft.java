package com.svedentsov.qa.audit.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Domain-owned part of an event. Actor, authorization scope and request
 * correlation intentionally live in {@link TrustedAuditContext}.
 */
public record AuditEventDraft(
        String eventType,
        short schemaVersion,
        Instant occurredAt,
        AuditOutcome outcome,
        String reasonCode,
        String diagnosticRef,
        AuditTarget target,
        AuditSource source,
        Object changes,
        Map<String, Object> metadata
) {

    public AuditEventDraft {
        target = target == null ? AuditTarget.none() : target;
        changes = changes == null ? List.of() : changes;
        metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
    }
}
