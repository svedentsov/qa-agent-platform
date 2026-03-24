package com.svedentsov.rag.knowledge.repository;

import com.svedentsov.rag.knowledge.domain.KnowledgeCollection;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeCollectionRepository extends ReactiveCrudRepository<KnowledgeCollection, UUID> {

    Flux<KnowledgeCollection> findAllByOrderByNameAsc();

    Flux<KnowledgeCollection> findByStatusOrderByNameAsc(String status);

    Mono<KnowledgeCollection> findByName(String name);

    @Query("""
            SELECT COUNT(*) FROM knowledge_page_collections WHERE collection_id = :collectionId
            """)
    Mono<Long> countPagesByCollectionId(UUID collectionId);

    @Query("""
            SELECT COUNT(*) FROM knowledge_file_collections WHERE collection_id = :collectionId
            """)
    Mono<Long> countFilesByCollectionId(UUID collectionId);
}
