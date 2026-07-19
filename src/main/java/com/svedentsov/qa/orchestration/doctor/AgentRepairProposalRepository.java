package com.svedentsov.qa.orchestration.doctor;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Repair Proposal Repository для контура диагностики Agent Doctor.
 */
public interface AgentRepairProposalRepository extends ReactiveCrudRepository<AgentRepairProposal, UUID> {
    Flux<AgentRepairProposal> findByDiagnosisIdOrderByCreatedAtDesc(UUID diagnosisId);

    Mono<Long> countByStatus(String status);
}
