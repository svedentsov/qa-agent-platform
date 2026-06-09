package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactRepository extends ReactiveCrudRepository<Artifact, UUID> {

    Mono<Artifact> findFirstByRunIdOrderByCreatedAtDesc(UUID runId);

    Flux<Artifact> findByTemplateIdOrderByCreatedAtDesc(UUID templateId);
}
