package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactReview;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactReviewRepository extends ReactiveCrudRepository<ArtifactReview, UUID> {

    Flux<ArtifactReview> findByRunIdOrderByCreatedAtAsc(UUID runId);

    Flux<ArtifactReview> findByArtifactIdOrderByCreatedAtAsc(UUID artifactId);

    Mono<ArtifactReview> findFirstByArtifactIdOrderByCreatedAtDesc(UUID artifactId);
}
