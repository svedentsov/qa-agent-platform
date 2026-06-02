package com.svedentsov.qa.knowledge.repository;

import com.svedentsov.qa.knowledge.domain.KnowledgeSpace;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeSpaceRepository extends ReactiveCrudRepository<KnowledgeSpace, UUID> {

    @Query("""
            SELECT * FROM knowledge_spaces
            ORDER BY sort_order ASC, name ASC
            """)
    Flux<KnowledgeSpace> findAllOrdered();

    @Query("""
            SELECT * FROM knowledge_spaces
            WHERE status = :status
            ORDER BY sort_order ASC, name ASC
            """)
    Flux<KnowledgeSpace> findByStatusOrdered(String status);

    Mono<KnowledgeSpace> findByName(String name);

    @Query("""
            SELECT COALESCE(MAX(sort_order), 0) FROM knowledge_spaces
            """)
    Mono<Integer> findMaxSortOrder();


    @Query("""
            SELECT COUNT(*)
            FROM knowledge_pages
            WHERE space_id = :spaceId
            """)
    Mono<Long> countPagesBySpaceId(UUID spaceId);

    @Query("""
            SELECT COUNT(*)
            FROM file_metadata
            WHERE space_id = :spaceId
            """)
    Mono<Long> countFilesBySpaceId(UUID spaceId);

    @Query("""
            SELECT id
            FROM knowledge_pages
            WHERE space_id = :spaceId
            """)
    Flux<UUID> findPageIdsBySpaceId(UUID spaceId);

    @Query("""
            SELECT id
            FROM file_metadata
            WHERE space_id = :spaceId
            """)
    Flux<UUID> findFileIdsBySpaceId(UUID spaceId);


    @Query("""
            UPDATE knowledge_pages
            SET space_id = NULL
            WHERE space_id = :spaceId
            """)
    @Modifying
    Mono<Void> detachPages(UUID spaceId);

    @Query("""
            UPDATE file_metadata
            SET space_id = NULL
            WHERE space_id = :spaceId
            """)
    @Modifying
    Mono<Void> detachFiles(UUID spaceId);
}
