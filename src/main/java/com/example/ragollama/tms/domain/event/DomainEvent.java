package com.example.ragollama.tms.domain.event;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Базовый класс для domain events TMS модуля.
 */
public abstract class DomainEvent {

    private final UUID eventId;
    private final OffsetDateTime occurredAt;
    private final UUID projectId;
    private final String eventType;

    protected DomainEvent(UUID projectId, String eventType) {
        this.eventId = UUID.randomUUID();
        this.occurredAt = OffsetDateTime.now();
        this.projectId = projectId;
        this.eventType = eventType;
    }

    public UUID getEventId() {
        return eventId;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public UUID getProjectId() {
        return projectId;
    }

    public String getEventType() {
        return eventType;
    }
}