package com.svedentsov.qa.knowledge.document.repository;

import com.svedentsov.qa.knowledge.document.domain.KnowledgeDocumentGenerationEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface KnowledgeDocumentGenerationEventRepository extends ReactiveCrudRepository<KnowledgeDocumentGenerationEvent, UUID> {

    Flux<KnowledgeDocumentGenerationEvent> findByRunIdOrderByCreatedAtAsc(UUID runId);
}
