package com.svedentsov.qa.orchestration.durability;

import java.util.Objects;
import java.util.Optional;

/** Exact idempotency/inbox decision over key, request fingerprint and consumer identity. */
public final class IdempotencyInboxPolicy {

    public Decision decide(Request request, Optional<InboxEntry> existingEntry) {
        Request incoming = Objects.requireNonNull(request, "request");
        Optional<InboxEntry> existing = Objects.requireNonNull(existingEntry, "existingEntry");
        if (existing.isEmpty()) {
            return new Decision.AcceptNew(incoming);
        }
        InboxEntry persisted = existing.orElseThrow();
        Decision.Conflict conflict = conflict(incoming, persisted);
        if (conflict != null) {
            return conflict;
        }
        return switch (persisted.status()) {
            case PROCESSING -> new Decision.AlreadyProcessing(
                    persisted.idempotencyKey(), persisted.consumer());
            case COMPLETED -> new Decision.ReplayReceipt(
                    persisted.idempotencyKey(), persisted.consumer(), persisted.receiptReference());
            case REJECTED -> new Decision.ReplayFailure(
                    persisted.idempotencyKey(), persisted.consumer(), persisted.failureCode());
        };
    }

    private Decision.Conflict conflict(Request incoming, InboxEntry persisted) {
        if (!persisted.idempotencyKey().equals(incoming.idempotencyKey())) {
            return new Decision.Conflict(
                    ConflictField.IDEMPOTENCY_KEY,
                    persisted.idempotencyKey(),
                    incoming.idempotencyKey());
        }
        if (!persisted.requestFingerprint().equals(incoming.requestFingerprint())) {
            return new Decision.Conflict(
                    ConflictField.REQUEST_FINGERPRINT,
                    persisted.requestFingerprint(),
                    incoming.requestFingerprint());
        }
        if (!persisted.consumer().equals(incoming.consumer())) {
            return new Decision.Conflict(
                    ConflictField.CONSUMER,
                    persisted.consumer(),
                    incoming.consumer());
        }
        return null;
    }

    public record Request(
            String idempotencyKey,
            String requestFingerprint,
            String consumer
    ) {
        public Request {
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
            requestFingerprint = requireText(requestFingerprint, "requestFingerprint");
            consumer = requireText(consumer, "consumer");
        }
    }

    public record InboxEntry(
            String idempotencyKey,
            String requestFingerprint,
            String consumer,
            InboxStatus status,
            String receiptReference,
            String failureCode
    ) {
        public InboxEntry {
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
            requestFingerprint = requireText(requestFingerprint, "requestFingerprint");
            consumer = requireText(consumer, "consumer");
            status = Objects.requireNonNull(status, "status");
            receiptReference = normalize(receiptReference);
            failureCode = normalize(failureCode);
            boolean receiptRequired = status == InboxStatus.COMPLETED;
            boolean failureRequired = status == InboxStatus.REJECTED;
            if (receiptRequired != (receiptReference != null)) {
                throw new IllegalArgumentException(
                        "receiptReference must be present only for COMPLETED inbox entries");
            }
            if (failureRequired != (failureCode != null)) {
                throw new IllegalArgumentException(
                        "failureCode must be present only for REJECTED inbox entries");
            }
        }
    }

    public enum InboxStatus {
        PROCESSING,
        COMPLETED,
        REJECTED
    }

    public enum ConflictField {
        IDEMPOTENCY_KEY,
        REQUEST_FINGERPRINT,
        CONSUMER
    }

    public sealed interface Decision {

        record AcceptNew(Request request) implements Decision {
            public AcceptNew {
                request = Objects.requireNonNull(request, "request");
            }
        }

        record AlreadyProcessing(String idempotencyKey, String consumer) implements Decision {
            public AlreadyProcessing {
                idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
                consumer = requireText(consumer, "consumer");
            }
        }

        record ReplayReceipt(
                String idempotencyKey,
                String consumer,
                String receiptReference
        ) implements Decision {
            public ReplayReceipt {
                idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
                consumer = requireText(consumer, "consumer");
                receiptReference = requireText(receiptReference, "receiptReference");
            }
        }

        record ReplayFailure(
                String idempotencyKey,
                String consumer,
                String failureCode
        ) implements Decision {
            public ReplayFailure {
                idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
                consumer = requireText(consumer, "consumer");
                failureCode = requireText(failureCode, "failureCode");
            }
        }

        record Conflict(
                ConflictField field,
                String persistedValue,
                String requestedValue
        ) implements Decision {
            public Conflict {
                field = Objects.requireNonNull(field, "field");
                persistedValue = requireText(persistedValue, "persistedValue");
                requestedValue = requireText(requestedValue, "requestedValue");
            }
        }
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
