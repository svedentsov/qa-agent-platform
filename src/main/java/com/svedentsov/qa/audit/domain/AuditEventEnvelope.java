package com.svedentsov.qa.audit.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEventEnvelope(
        UUID eventId,
        String eventType,
        short schemaVersion,
        AuditCategory category,
        Instant occurredAt,
        Instant observedAt,
        Instant recordedAt,
        String environment,
        String action,
        AuditOutcome outcome,
        AuditSeverity severity,
        String summaryCode,
        String reasonCode,
        String diagnosticRef,
        AuditPrincipal actor,
        AuditPrincipal initiator,
        AuditPrincipal parentActor,
        UUID impersonatorUserId,
        String authType,
        String tokenFingerprint,
        String remoteAddress,
        String userAgent,
        AuditTarget target,
        AuditResourceScope scope,
        AuditCorrelation correlation,
        AuditSource source,
        Object changes,
        Map<String, Object> metadata,
        AuditDataClassification dataClassification,
        AuditRedactionStatus redactionStatus,
        String retentionClass,
        String integrityHash
) {

    public AuditEventEnvelope {
        metadata = Map.copyOf(metadata == null ? Map.of() : metadata);
    }
}
