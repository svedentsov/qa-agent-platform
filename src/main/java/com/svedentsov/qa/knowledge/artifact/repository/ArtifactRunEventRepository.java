package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface ArtifactRunEventRepository extends ReactiveCrudRepository<ArtifactRunEvent, UUID> {

    Flux<ArtifactRunEvent> findByRunIdOrderByCreatedAtAsc(UUID runId);

    Flux<ArtifactRunEvent> findByRunIdAndStageOrderByCreatedAtAsc(UUID runId, String stage);
}
