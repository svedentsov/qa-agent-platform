package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourCandidatePage;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .NeighbourSearchReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .SemanticDuplicateRequest;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Bounded approximate-nearest-neighbour boundary for semantic clustering.
 *
 * <p>Implementations keep embeddings behind this port and expose exact-scored
 * candidates as a backpressured sequence of bounded pages. No source push text
 * or recipient identity crosses this boundary. Implementations are algorithms
 * or adapters, not platform agents.</p>
 */
@FunctionalInterface
public interface PushSemanticNeighbourPort {

    Mono<NeighbourCandidateStream> findCandidates(
            SemanticDuplicateRequest request
    );

    /**
     * Search provenance is available before page consumption. A Postgres
     * adapter can therefore validate the indexed vector snapshot once and then
     * stream keyset- or cursor-backed pages without materializing all edges.
     */
    record NeighbourCandidateStream(
            NeighbourSearchReceipt receipt,
            Flux<NeighbourCandidatePage> pages
    ) {

        public NeighbourCandidateStream {
            Objects.requireNonNull(receipt, "receipt");
            Objects.requireNonNull(pages, "pages");
        }
    }
}
