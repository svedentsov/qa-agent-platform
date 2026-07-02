package com.svedentsov.qa.orchestration.runtime.proposal;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * R2DBC-репозиторий для изменений памяти и навыков только через предложения.
 */
public interface AgentRuntimeUpdateProposalRepository extends ReactiveCrudRepository<AgentRuntimeUpdateProposal, UUID> {

    Flux<AgentRuntimeUpdateProposal> findBySessionIdAndStatusOrderByCreatedAtDesc(UUID sessionId, String status);

    Flux<AgentRuntimeUpdateProposal> findByStatusOrderByCreatedAtDesc(String status);
}
