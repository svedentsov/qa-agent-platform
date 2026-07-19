package com.svedentsov.qa.shared.audit.spi;

import java.time.Instant;

/**
 * Privacy-minimal durable fact emitted by a source boundary before canonical Audit projection.
 *
 * <p>The shared contract deliberately contains only an expected event type and stable technical
 * source coordinates. Actor, target, request data, credentials and display values are forbidden.
 * Producer-to-event ownership is an Audit policy and is therefore validated by the Audit adapter,
 * not by this leaf SPI.</p>
 */
public record AuditRuntimeSourceReceipt(
        String producerId,
        String expectedEventType,
        Instant occurredAt,
        String sourceSystem,
        String sourceRecordType,
        String sourceRecordId,
        long sourceSequence
) {

    public AuditRuntimeSourceReceipt {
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
            throw new IllegalArgumentException(field + " must be a safe non-blank technical value");
        }
        return normalized;
    }
}
