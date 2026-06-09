package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactValidationResultRepository extends ReactiveCrudRepository<ArtifactValidationResult, UUID> {

    Flux<ArtifactValidationResult> findByRunIdOrderByCreatedAtAsc(UUID runId);

    Mono<Void> deleteByRunId(UUID runId);
}
