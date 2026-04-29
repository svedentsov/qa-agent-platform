package com.svedentsov.qa.agentops.domain.lineage.repository;

import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsEvidenceArtifactRepository extends ReactiveCrudRepository<AgentOpsEvidenceArtifact, UUID> {

    Flux<AgentOpsEvidenceArtifact> findByRunIdOrderByCreatedAtAsc(UUID runId);
}
