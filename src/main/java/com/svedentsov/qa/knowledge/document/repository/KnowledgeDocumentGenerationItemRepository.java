package com.svedentsov.qa.knowledge.document.repository;

import com.svedentsov.qa.knowledge.document.domain.KnowledgeDocumentGenerationItem;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface KnowledgeDocumentGenerationItemRepository extends ReactiveCrudRepository<KnowledgeDocumentGenerationItem, UUID> {

    Flux<KnowledgeDocumentGenerationItem> findByRunIdOrderByOutputKeyAsc(UUID runId);
}
