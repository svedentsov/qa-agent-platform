package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only current-default selection history for evaluator publications.
 */
public interface PushEvaluatorProfileDefaultPort {

    Mono<DefaultEvent> append(
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    );

    Mono<DefaultEvent> appendIfChanged(
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    );

    Mono<DefaultEvent> findLatest(UUID projectId);

    record DefaultEvent(
        UUID id,
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    ) {

        public DefaultEvent {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(publicationId, "publicationId");
            if (selectedBy == null || selectedBy.isBlank()
                || selectedBy.trim().length() > 255) {
                throw new IllegalArgumentException("selectedBy is invalid");
            }
            selectedBy = selectedBy.trim();
            Objects.requireNonNull(selectedAt, "selectedAt");
        }
    }
}
