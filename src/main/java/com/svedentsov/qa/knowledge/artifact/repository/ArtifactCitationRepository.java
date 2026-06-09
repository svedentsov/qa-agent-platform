package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface ArtifactCitationRepository extends ReactiveCrudRepository<ArtifactCitation, UUID> {

    Flux<ArtifactCitation> findByArtifactIdOrderByArtifactFieldPathAsc(UUID artifactId);
}
