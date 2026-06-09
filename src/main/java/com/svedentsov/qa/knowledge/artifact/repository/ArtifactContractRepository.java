package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ArtifactContractRepository extends ReactiveCrudRepository<ArtifactContract, UUID> {

    @Query("""
            SELECT * FROM artifact_contracts
            WHERE status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY artifact_type ASC, schema_version DESC
            """)
    Flux<ArtifactContract> findActiveOrderByArtifactType();

    @Query("""
            SELECT * FROM artifact_contracts
            WHERE artifact_type = :artifactType
              AND status IN ('STABLE', 'EXPERIMENTAL')
            ORDER BY schema_version DESC
            LIMIT 1
            """)
    Mono<ArtifactContract> findLatestActiveByArtifactType(@Param("artifactType") String artifactType);
}
