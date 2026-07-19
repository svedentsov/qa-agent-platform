package com.svedentsov.qa.audit.application;

import java.time.Instant;

/**
 * Privacy-minimal durable fact emitted by a domain boundary before its canonical Audit producer.
 *
 * <p>The receipt deliberately contains only the expected event type and stable technical source
 * coordinates. Actor, target, request data, credentials and display values are forbidden.</p>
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
        AuditRuntimeExpectationCoverageRegistry.InstrumentedProducer producer =
                AuditRuntimeExpectationCoverageRegistry.producers().get(producerId);
        if (producer == null || !producer.eventTypes().contains(expectedEventType)) {
            throw new IllegalArgumentException(
                    "Runtime receipt event type is not owned by producer " + producerId
            );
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
