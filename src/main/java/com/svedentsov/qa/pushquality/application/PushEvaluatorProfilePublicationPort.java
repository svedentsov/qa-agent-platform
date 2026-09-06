package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only persistence boundary for evaluator evaluator-pinned publications.
 */
public interface PushEvaluatorProfilePublicationPort {

    Mono<StoredPublication> append(Publication publication, String actorId);

    Mono<StoredPublication> find(UUID projectId, UUID profileId, long profileVersion);

    Mono<StoredPublication> findPublished(
        UUID projectId,
        UUID profileId,
        long profileVersion
    );

    Mono<StoredPublication> findById(UUID projectId, UUID publicationId);

    record StoredPublication(
        UUID id,
        Publication publication,
        String publishedBy,
        Instant persistedAt
    ) {

        public StoredPublication {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(publication, "publication");
            if (publishedBy == null || publishedBy.isBlank()
                || publishedBy.length() > 255) {
                throw new IllegalArgumentException("publishedBy is invalid");
            }
            Objects.requireNonNull(persistedAt, "persistedAt");
        }

        /**
         * Read-only composition with an append-only runtime sidecar.
         */
        public StoredPublication withRuntimeConfiguration(
            com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.RuntimeConfiguration configuration
        ) {
            return new StoredPublication(
                id,
                publication.withRuntimeConfiguration(configuration),
                publishedBy,
                persistedAt
            );
        }
    }
}
