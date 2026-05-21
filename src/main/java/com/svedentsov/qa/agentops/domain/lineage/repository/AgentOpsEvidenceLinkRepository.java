package com.svedentsov.qa.agentops.domain.lineage.repository;

import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsEvidenceLinkRepository extends ReactiveCrudRepository<AgentOpsEvidenceLink, UUID> {

    Flux<AgentOpsEvidenceLink> findByRunIdOrderByUpdatedAtDesc(UUID runId);

    Flux<AgentOpsEvidenceLink> findByRunIdAndMetricCodeAndObjectRef(UUID runId, String metricCode, String objectRef);
}
