package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Resolves the selected immutable evaluator publication.
 *
 * <p>The selector intentionally uses only evaluator default/publication lineage. A
 * publication without its complete runtime configuration is never eligible
 * for a new run.</p>
 */
@Component
public final class PushEvaluatorProfileRuntimeSelector {

    private final PushEvaluatorProfilePublicationPort publications;
    private final PushEvaluatorProfileDefaultPort defaults;

    public PushEvaluatorProfileRuntimeSelector(
            PushEvaluatorProfilePublicationPort publications,
            PushEvaluatorProfileDefaultPort defaults
    ) {
        this.publications = Objects.requireNonNull(
                publications,
                "publications"
        );
        this.defaults = Objects.requireNonNull(defaults, "defaults");
    }

    public Mono<StoredPublication> selected(
            UUID projectId,
            UUID requestedProfileId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(requestedProfileId, "requestedProfileId");
        return defaults.findLatest(projectId)
                .flatMap(event -> publications.findById(
                        projectId,
                        event.publicationId()
                ))
                .filter(stored -> requestedProfileId.equals(
                        stored.publication().profileId()
                ))
                .filter(stored -> stored.publication()
                        .hasStandaloneRuntimeConfiguration());
    }

    /** Returns the sole eligible evaluator default for a new operational run. */
    public Mono<StoredPublication> selectedDefault(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return defaults.findLatest(projectId)
                .flatMap(event -> publications.findById(
                        projectId,
                        event.publicationId()
                ))
                .filter(stored -> stored.publication()
                        .hasStandaloneRuntimeConfiguration());
    }
}
