package com.svedentsov.qa.audit.application;

/** Aggregate-only expected/actual classification for one closed producer class. */
public record AuditRuntimeProducerCompleteness(
        String producerId,
        long expectedEvents,
        long actualEvents,
        long missingEvents,
        long duplicateEvents,
        long eventTypeMismatches,
        long integrityMismatches,
        long pendingExpectations,
        long oldestViolationAgeSeconds
) {
    public AuditRuntimeProducerCompleteness {
        if (producerId == null || producerId.isBlank()) {
            throw new IllegalArgumentException("producerId must be non-blank");
        }
        requireNonNegative(expectedEvents, "expectedEvents");
        requireNonNegative(actualEvents, "actualEvents");
        requireNonNegative(missingEvents, "missingEvents");
        requireNonNegative(duplicateEvents, "duplicateEvents");
        requireNonNegative(eventTypeMismatches, "eventTypeMismatches");
        requireNonNegative(integrityMismatches, "integrityMismatches");
        requireNonNegative(pendingExpectations, "pendingExpectations");
        requireNonNegative(oldestViolationAgeSeconds, "oldestViolationAgeSeconds");
        long classified = actualEvents + missingEvents + duplicateEvents
                + eventTypeMismatches + integrityMismatches;
        if (classified != expectedEvents) {
            throw new IllegalArgumentException(
                    "Every mature expectation must have exactly one classification"
            );
        }
    }

    public boolean hasViolation() {
        return missingEvents > 0
                || duplicateEvents > 0
                || eventTypeMismatches > 0
                || integrityMismatches > 0;
    }

    public static AuditRuntimeProducerCompleteness empty(String producerId) {
        return new AuditRuntimeProducerCompleteness(producerId, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    private static void requireNonNegative(long value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative");
        }
    }
}
