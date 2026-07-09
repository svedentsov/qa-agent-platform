package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Learning Evaluation Run Repository для контура обучения agent runtime.
 */
public interface AgentLearningEvaluationRunRepository extends ReactiveCrudRepository<AgentLearningEvaluationRun, UUID> {

    Flux<AgentLearningEvaluationRun> findByCandidateIdOrderByCreatedAtDesc(UUID candidateId);
}

