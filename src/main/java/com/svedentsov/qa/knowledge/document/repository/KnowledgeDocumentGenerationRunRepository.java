package com.svedentsov.qa.knowledge.document.repository;

import com.svedentsov.qa.knowledge.document.domain.KnowledgeDocumentGenerationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface KnowledgeDocumentGenerationRunRepository extends ReactiveCrudRepository<KnowledgeDocumentGenerationRun, UUID> {

    @Query("""
            SELECT * FROM knowledge_document_generation_runs
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<KnowledgeDocumentGenerationRun> findRecent(int limit);

    @Query("""
            SELECT * FROM knowledge_document_generation_runs
            WHERE source_type = :sourceType AND source_id = :sourceId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<KnowledgeDocumentGenerationRun> findRecentBySource(String sourceType, UUID sourceId, int limit);
}
