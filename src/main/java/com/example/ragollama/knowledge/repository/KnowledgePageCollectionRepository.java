package com.example.ragollama.knowledge.repository;

import com.example.ragollama.knowledge.domain.KnowledgePageCollection;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgePageCollectionRepository extends ReactiveCrudRepository<KnowledgePageCollection, UUID> {

    Flux<KnowledgePageCollection> findByCollectionId(UUID collectionId);

    Flux<KnowledgePageCollection> findByPageId(UUID pageId);

    Mono<KnowledgePageCollection> findByPageIdAndCollectionId(UUID pageId, UUID collectionId);

    @Modifying
    @Query("DELETE FROM knowledge_page_collections WHERE page_id = :pageId AND collection_id = :collectionId")
    Mono<Void> deleteByPageIdAndCollectionId(UUID pageId, UUID collectionId);

    @Modifying
    @Query("DELETE FROM knowledge_page_collections WHERE page_id = :pageId")
    Mono<Void> deleteByPageId(UUID pageId);

    @Modifying
    @Query("DELETE FROM knowledge_page_collections WHERE collection_id = :collectionId")
    Mono<Void> deleteByCollectionId(UUID collectionId);
}
