package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Hook for the canonical audit boundary. Implementations must be idempotent by
 * childRunId because an admitted command can be replayed.
 */
@FunctionalInterface
public interface PushCorrectedRunAuditPort {

    Mono<Void> correctedRunAdmitted(Event event);

    record Event(
            UUID projectId,
            UUID childRunId,
            UUID parentRunId,
            UUID sourceRowId,
            UUID rowEvaluationId,
            String actorId,
            Instant occurredAt
    ) {

        public Event {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(childRunId, "childRunId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (actorId == null || actorId.isBlank()) {
                throw new IllegalArgumentException("actorId is required");
            }
            actorId = actorId.trim();
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }
}
