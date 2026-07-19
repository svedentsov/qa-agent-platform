package com.svedentsov.qa.orchestration.doctor;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Health Scan Repository для контура диагностики Agent Doctor.
 */
public interface AgentHealthScanRepository extends ReactiveCrudRepository<AgentHealthScan, UUID> {
    Flux<AgentHealthScan> findAllByOrderByCreatedAtDesc();

    Flux<AgentHealthScan> findByAgentIdOrderByCreatedAtDesc(String agentId);

    Flux<AgentHealthScan> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
