package com.svedentsov.qa.orchestration.memory;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Experience Record Repository для контура памяти опыта агентов.
 */
public interface AgentExperienceRecordRepository extends ReactiveCrudRepository<AgentExperienceRecord, UUID> {

    Flux<AgentExperienceRecord> findAllByOrderByUpdatedAtDesc();

    Flux<AgentExperienceRecord> findByStatusOrderByUpdatedAtDesc(String status);

    Mono<Long> countByStatus(String status);
}
