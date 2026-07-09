package com.svedentsov.qa.orchestration.memory;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Experience Audit Event Repository для контура памяти опыта агентов.
 */
public interface AgentExperienceAuditEventRepository extends ReactiveCrudRepository<AgentExperienceAuditEvent, UUID> {

    Flux<AgentExperienceAuditEvent> findByRecordIdOrderByCreatedAtDesc(UUID recordId);
}
