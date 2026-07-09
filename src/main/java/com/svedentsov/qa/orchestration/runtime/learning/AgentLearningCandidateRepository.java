package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Learning Candidate Repository для контура обучения agent runtime.
 */
public interface AgentLearningCandidateRepository extends ReactiveCrudRepository<AgentLearningCandidate, UUID> {

    Flux<AgentLearningCandidate> findByStatusOrderByCreatedAtDesc(String status);

    Flux<AgentLearningCandidate> findAllByOrderByCreatedAtDesc();

    Mono<AgentLearningCandidate> findBySourceProposalId(UUID sourceProposalId);

    Mono<AgentLearningCandidate> findFirstBySourceTrajectoryIdAndCandidateTypeAndTargetRefOrderByCreatedAtDesc(
            UUID sourceTrajectoryId,
            String candidateType,
            String targetRef
    );
}
