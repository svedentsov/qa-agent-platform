package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface KnowledgeDecompositionRunEventRepository
        extends ReactiveCrudRepository<KnowledgeDecompositionRunEvent, UUID> {

    Flux<KnowledgeDecompositionRunEvent> findByRunIdOrderByCreatedAtAsc(UUID runId);
}
