package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionCategory;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeDecompositionCategoryRepository extends ReactiveCrudRepository<KnowledgeDecompositionCategory, UUID> {

    @Query("""
            SELECT * FROM knowledge_decomposition_categories
            WHERE (:includeDisabled = TRUE OR enabled = TRUE)
              AND (
                    scope_type = 'GLOBAL'
                    OR (:spaceId IS NOT NULL AND scope_type = 'SPACE' AND space_id = :spaceId)
                    OR (:projectId IS NOT NULL AND scope_type = 'PROJECT' AND project_id = :projectId)
              )
            ORDER BY
                CASE scope_type
                    WHEN 'PROJECT' THEN 0
                    WHEN 'SPACE' THEN 1
                    ELSE 2
                END,
                sort_order ASC,
                name ASC
            """)
    Flux<KnowledgeDecompositionCategory> findAvailable(
            @Param("spaceId") UUID spaceId,
            @Param("projectId") UUID projectId,
            @Param("includeDisabled") boolean includeDisabled);

    @Query("""
            SELECT * FROM knowledge_decomposition_categories
            WHERE (:includeDisabled = TRUE OR enabled = TRUE)
            ORDER BY scope_type ASC, sort_order ASC, name ASC
            """)
    Flux<KnowledgeDecompositionCategory> findAllOrdered(@Param("includeDisabled") boolean includeDisabled);

    @Query("""
            SELECT * FROM knowledge_decomposition_categories
            WHERE key = :key
              AND scope_type = :scopeType
              AND (
                    (:scopeType = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
                    OR (:scopeType = 'SPACE' AND space_id = :spaceId)
                    OR (:scopeType = 'PROJECT' AND project_id = :projectId)
              )
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionCategory> findByScopeAndKey(
            @Param("scopeType") String scopeType,
            @Param("spaceId") UUID spaceId,
            @Param("projectId") UUID projectId,
            @Param("key") String key);

    @Query("""
            SELECT COALESCE(MAX(sort_order), 0)
            FROM knowledge_decomposition_categories
            WHERE scope_type = :scopeType
              AND (
                    (:scopeType = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
                    OR (:scopeType = 'SPACE' AND space_id = :spaceId)
                    OR (:scopeType = 'PROJECT' AND project_id = :projectId)
              )
            """)
    Mono<Integer> findMaxSortOrder(
            @Param("scopeType") String scopeType,
            @Param("spaceId") UUID spaceId,
            @Param("projectId") UUID projectId);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_categories
            SET enabled = :enabled,
                updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> updateEnabled(@Param("id") UUID id, @Param("enabled") boolean enabled);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_categories
            SET sort_order = :sortOrder,
                updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> updateSortOrder(@Param("id") UUID id, @Param("sortOrder") int sortOrder);
}
