package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatchRun;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface ArtifactDecompositionBatchRunRepository extends ReactiveCrudRepository<ArtifactDecompositionBatchRun, UUID> {

    Flux<ArtifactDecompositionBatchRun> findByBatchIdOrderByOrdinalAsc(UUID batchId);

    Flux<ArtifactDecompositionBatchRun> findByRunId(UUID runId);
}
