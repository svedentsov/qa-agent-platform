package com.svedentsov.qa.pushquality.application.port.audit;

import java.time.Instant;

/** Privacy-minimal Push Quality fact awaiting durable audit registration. */
public record PushAuditReceipt(
    String producerId,
    String expectedEventType,
    Instant occurredAt,
    String sourceSystem,
    String sourceRecordType,
    String sourceRecordId,
    long sourceSequence
) {

    public PushAuditReceipt {
        producerId = required(producerId, "producerId", 100);
        expectedEventType = required(expectedEventType, "expectedEventType", 160);
        sourceSystem = required(sourceSystem, "sourceSystem", 80);
        sourceRecordType = required(sourceRecordType, "sourceRecordType", 100);
        sourceRecordId = required(sourceRecordId, "sourceRecordId", 200);
        if (occurredAt == null) {
            throw new IllegalArgumentException("occurredAt is required");
        }
        if (sourceSequence < 0) {
            throw new IllegalArgumentException("sourceSequence must be non-negative");
        }
    }

    private static String required(String value, String field, int maxLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength
            || normalized.indexOf('\r') >= 0 || normalized.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(
                field + " must be a safe non-blank technical value"
            );
        }
        return normalized;
    }
}
