package com.svedentsov.qa.orchestration.improvement.contract;

import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.UUID;

/** Read-only boundary from improvement logic to completed-run storage. */
public interface CompletedRunEvidenceQueryPort {

    Mono<CompletedRunEvidence> findById(UUID trajectoryId);

    Flux<CompletedRunEvidence> search(Search search);

    /** Bounded read request shared by diagnostics and improvement features. */
    record Search(
            Instant createdFrom,
            Instant createdTo,
            String interactionMode,
            int limit
    ) {
        public Search {
            interactionMode = interactionMode == null ? "" : interactionMode.trim();
            limit = Math.max(1, Math.min(limit, 2000));
        }
    }
}
