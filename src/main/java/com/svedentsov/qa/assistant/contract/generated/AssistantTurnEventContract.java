package com.svedentsov.qa.assistant.contract.generated;

import java.time.Instant;
import java.util.UUID;

/** Generated from assistant-contract-v1.schema.json. Do not edit manually. */
public interface AssistantTurnEventContract {
    int schemaVersion();
    UUID eventId();
    long sequence();
    UUID runId();
    UUID sessionId();
    UUID correlationId();
    String provenance();
    String eventType();
    Instant occurredAt();
    Object payload();
}
