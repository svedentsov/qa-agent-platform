package com.svedentsov.qa.assistant.contract;

import java.time.Instant;
import java.util.UUID;

public record TurnEventEnvelope(
        int schemaVersion,
        UUID eventId,
        long sequence,
        UUID runId,
        UUID sessionId,
        UUID correlationId,
        String provenance,
        String eventType,
        Instant occurredAt,
        AssistantEventPayload payload
) implements com.svedentsov.qa.assistant.contract.generated.AssistantTurnEventContract {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public TurnEventEnvelope {
        if (schemaVersion != CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported schemaVersion: " + schemaVersion);
        }
        if (eventId == null || sequence < 0 || correlationId == null || occurredAt == null || payload == null) {
            throw new IllegalArgumentException("event identity, sequence, time and payload are required");
        }
        provenance = provenance == null || provenance.isBlank() ? "UNKNOWN" : provenance.trim();
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType is required");
        }
        eventType = eventType.trim();
    }
}
