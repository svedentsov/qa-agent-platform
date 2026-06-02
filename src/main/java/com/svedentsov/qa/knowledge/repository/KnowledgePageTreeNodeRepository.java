package com.svedentsov.qa.knowledge.repository;

import com.svedentsov.qa.knowledge.domain.KnowledgePageTreeNode;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgePageTreeNodeRepository extends ReactiveCrudRepository<KnowledgePageTreeNode, UUID> {

    Flux<KnowledgePageTreeNode> findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc();

    Flux<KnowledgePageTreeNode> findBySpaceIdOrderByParentIdAscSortOrderAscTitleAsc(UUID spaceId);

    Mono<KnowledgePageTreeNode> findBySpaceIdAndItemTypeAndItemId(UUID spaceId, String itemType, UUID itemId);

    @Query("""
            SELECT * FROM knowledge_page_tree_nodes
            WHERE space_id = :spaceId AND parent_id IS NULL
            ORDER BY sort_order ASC, title ASC
            """)
    Flux<KnowledgePageTreeNode> findRootNodesBySpaceId(@Param("spaceId") UUID spaceId);

    Flux<KnowledgePageTreeNode> findBySpaceIdAndParentIdOrderBySortOrderAscTitleAsc(UUID spaceId, UUID parentId);

    @Query("""
            SELECT COALESCE(MAX(sort_order), -10)
            FROM knowledge_page_tree_nodes
            WHERE space_id = :spaceId AND parent_id IS NULL
            """)
    Mono<Integer> findMaxRootSortOrder(@Param("spaceId") UUID spaceId);

    @Query("""
            SELECT COALESCE(MAX(sort_order), -10)
            FROM knowledge_page_tree_nodes
            WHERE space_id = :spaceId AND parent_id = :parentId
            """)
    Mono<Integer> findMaxChildSortOrder(@Param("spaceId") UUID spaceId, @Param("parentId") UUID parentId);

    @Modifying
    @Query("""
            UPDATE knowledge_page_tree_nodes
            SET parent_id = NULL, sort_order = :sortOrder, updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> moveNodeToRoot(@Param("id") UUID id, @Param("sortOrder") Integer sortOrder);

    @Modifying
    @Query("""
            UPDATE knowledge_page_tree_nodes
            SET parent_id = :parentId, sort_order = :sortOrder, updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> moveNode(@Param("id") UUID id, @Param("parentId") UUID parentId, @Param("sortOrder") Integer sortOrder);

    @Modifying
    @Query("""
            UPDATE knowledge_page_tree_nodes
            SET sort_order = :sortOrder, updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> updateSortOrder(@Param("id") UUID id, @Param("sortOrder") Integer sortOrder);

    @Modifying
    @Query("DELETE FROM knowledge_page_tree_nodes WHERE item_type = :itemType AND item_id = :itemId")
    Mono<Integer> deleteByItemTypeAndItemId(@Param("itemType") String itemType, @Param("itemId") UUID itemId);
}
