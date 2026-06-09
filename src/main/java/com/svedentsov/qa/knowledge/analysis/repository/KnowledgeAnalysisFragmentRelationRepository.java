package com.svedentsov.qa.knowledge.analysis.repository;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragmentRelation;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeAnalysisFragmentRelationRepository
        extends ReactiveCrudRepository<KnowledgeAnalysisFragmentRelation, UUID> {

    Flux<KnowledgeAnalysisFragmentRelation> findByRunId(UUID runId);

    Mono<Void> deleteByRunId(UUID runId);
}
