package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentLearningCandidateRevisionRepository
        extends ReactiveCrudRepository<AgentLearningCandidateRevision, UUID> {

    Mono<AgentLearningCandidateRevision> findByCandidateId(UUID candidateId);
}
