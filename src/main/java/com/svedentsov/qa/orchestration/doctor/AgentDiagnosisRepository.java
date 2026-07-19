package com.svedentsov.qa.orchestration.doctor;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Diagnosis Repository для контура диагностики Agent Doctor.
 */
public interface AgentDiagnosisRepository extends ReactiveCrudRepository<AgentDiagnosis, UUID> {
    Flux<AgentDiagnosis> findAllByOrderByUpdatedAtDesc();

    Flux<AgentDiagnosis> findByScanIdOrderByCreatedAtDesc(UUID scanId);

    Flux<AgentDiagnosis> findByStatusOrderByUpdatedAtDesc(String status);

    Mono<Long> countByStatus(String status);

    Mono<Long> countBySeverity(String severity);
}
