package com.example.ragollama.knowledge.repository;

import com.example.ragollama.knowledge.domain.KnowledgeFileCollection;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeFileCollectionRepository extends ReactiveCrudRepository<KnowledgeFileCollection, UUID> {

    Flux<KnowledgeFileCollection> findByCollectionId(UUID collectionId);

    Flux<KnowledgeFileCollection> findByFileId(UUID fileId);

    Mono<KnowledgeFileCollection> findByFileIdAndCollectionId(UUID fileId, UUID collectionId);

    @Modifying
    @Query("DELETE FROM knowledge_file_collections WHERE file_id = :fileId AND collection_id = :collectionId")
    Mono<Void> deleteByFileIdAndCollectionId(UUID fileId, UUID collectionId);

    @Modifying
    @Query("DELETE FROM knowledge_file_collections WHERE file_id = :fileId")
    Mono<Void> deleteByFileId(UUID fileId);

    @Modifying
    @Query("DELETE FROM knowledge_file_collections WHERE collection_id = :collectionId")
    Mono<Void> deleteByCollectionId(UUID collectionId);
}
