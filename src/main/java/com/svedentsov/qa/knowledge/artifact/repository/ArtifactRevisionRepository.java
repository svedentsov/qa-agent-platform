package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactRevisionRepository extends ReactiveCrudRepository<ArtifactRevision, UUID> {

    Flux<ArtifactRevision> findByArtifactIdOrderByRevisionNumberDesc(UUID artifactId);

    Mono<ArtifactRevision> findByArtifactIdAndRevisionNumber(UUID artifactId, Integer revisionNumber);

    @Query("""
            SELECT COALESCE(MAX(revision_number), 0)
            FROM artifact_revisions
            WHERE artifact_id = :artifactId
            """)
    Mono<Integer> findMaxRevisionNumber(@Param("artifactId") UUID artifactId);
}
