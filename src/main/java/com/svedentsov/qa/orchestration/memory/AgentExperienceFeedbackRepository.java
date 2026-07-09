package com.svedentsov.qa.orchestration.memory;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Experience Feedback Repository для контура памяти опыта агентов.
 */
public interface AgentExperienceFeedbackRepository extends ReactiveCrudRepository<AgentExperienceFeedback, UUID> {

    Flux<AgentExperienceFeedback> findByRecordIdOrderByCreatedAtDesc(UUID recordId);
}
