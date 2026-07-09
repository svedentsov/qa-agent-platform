package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Learning Candidate Event Repository для контура обучения agent runtime.
 */
public interface AgentLearningCandidateEventRepository extends ReactiveCrudRepository<AgentLearningCandidateEvent, UUID> {

    Flux<AgentLearningCandidateEvent> findByCandidateIdOrderByCreatedAtDesc(UUID candidateId);
}

