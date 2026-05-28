package com.svedentsov.qa.aiagenttesting.domain.run.repository;

import com.svedentsov.qa.aiagenttesting.domain.run.entity.TestbenchArtifact;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestbenchArtifactRepository extends R2dbcRepository<TestbenchArtifact, UUID> {

    Flux<TestbenchArtifact> findByRunIdOrderByCreatedAtDesc(UUID runId);
}
