package com.svedentsov.qa.knowledge.repository;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgePageRepository extends ReactiveCrudRepository<KnowledgePage, UUID> {

    /**
     * Найти все страницы, отсортированные по дате обновления (новые сначала)
     */
    Flux<KnowledgePage> findAllByOrderByUpdatedAtDesc();

    /**
     * Найти страницы по статусу
     */
    Flux<KnowledgePage> findByStatus(String status);

    /**
     * Найти страницы по статусу с сортировкой
     */
    Flux<KnowledgePage> findByStatusOrderByUpdatedAtDesc(String status);

    /**
     * Обновить статус страницы
     */
    @Modifying
    @Query("UPDATE knowledge_pages SET status = :status, error_message = :errorMessage, updated_at = NOW() WHERE id = :id")
    Mono<Integer> updateStatus(@Param("id") UUID id, @Param("status") String status, @Param("errorMessage") String errorMessage);

    /**
     * Поиск страниц по заголовку (contains)
     */
    @Query("SELECT * FROM knowledge_pages WHERE title ILIKE :pattern ORDER BY updated_at DESC")
    Flux<KnowledgePage> searchByTitle(@Param("pattern") String pattern);

    /**
     * Найти страницы, созданные после указанной даты
     */
    @Query("SELECT * FROM knowledge_pages WHERE created_at > :date ORDER BY created_at DESC")
    Flux<KnowledgePage> findByCreatedAtAfter(@Param("date") java.time.OffsetDateTime date);

    /**
     * Найти страницы, обновленные после указанной даты
     */
    @Query("SELECT * FROM knowledge_pages WHERE updated_at > :date ORDER BY updated_at DESC")
    Flux<KnowledgePage> findByUpdatedAtAfter(@Param("date") java.time.OffsetDateTime date);

    /**
     * Подсчитать количество страниц по статусу
     */
    @Query("SELECT COUNT(*) FROM knowledge_pages WHERE status = :status")
    Mono<Long> countByStatus(@Param("status") String status);

    Flux<KnowledgePage> findBySpaceIdOrderByUpdatedAtDesc(UUID spaceId);

    /**
     * Найти страницы по предыдущей версии
     */
    Flux<KnowledgePage> findByPreviousVersionId(UUID previousVersionId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND COALESCE(source_fragment_type, 'FULL_FILE') = 'FULL_FILE'
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findBySourceFileId(@Param("sourceFileId") UUID sourceFileId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
            ORDER BY COALESCE(source_order, 0) ASC, updated_at DESC
            """)
    Flux<KnowledgePage> findAllBySourceFileId(@Param("sourceFileId") UUID sourceFileId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_page_id = :sourcePageId
            ORDER BY COALESCE(source_order, 0) ASC, updated_at DESC
            """)
    Flux<KnowledgePage> findAllBySourcePageId(@Param("sourcePageId") UUID sourcePageId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND source_fragment_type = :sourceFragmentType
            ORDER BY COALESCE(source_order, 0) ASC, title ASC
            """)
    Flux<KnowledgePage> findBySourceFileIdAndSourceFragmentType(
            @Param("sourceFileId") UUID sourceFileId,
            @Param("sourceFragmentType") String sourceFragmentType);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND test_model_source = TRUE
            ORDER BY COALESCE(source_order, 0) ASC, title ASC
            """)
    Flux<KnowledgePage> findTestModelPagesBySourceFileId(@Param("sourceFileId") UUID sourceFileId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_page_id = :sourcePageId
              AND test_model_source = TRUE
            ORDER BY COALESCE(source_order, 0) ASC, title ASC
            """)
    Flux<KnowledgePage> findTestModelPagesBySourcePageId(@Param("sourcePageId") UUID sourcePageId);

    @Query("""
            SELECT * FROM knowledge_pages page
            WHERE COALESCE(page.test_model_source, FALSE) = TRUE
               OR (
                    COALESCE(page.test_model_source, FALSE) = FALSE
                    AND NOT EXISTS (
                        SELECT 1 FROM knowledge_pages child
                        WHERE COALESCE(child.test_model_source, FALSE) = TRUE
                          AND (
                              child.source_page_id = page.id
                              OR (
                                  page.source_file_id IS NOT NULL
                                  AND child.source_file_id = page.source_file_id
                              )
                          )
                    )
               )
            ORDER BY COALESCE(page.source_order, 0) ASC, page.title ASC
            """)
    Flux<KnowledgePage> findTraceabilityCandidatePages();

    Mono<KnowledgePage> findBySourceFileIdAndSourceFragmentId(UUID sourceFileId, String sourceFragmentId);

    Mono<KnowledgePage> findBySourcePageIdAndSourceFragmentId(UUID sourcePageId, String sourceFragmentId);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND source_fragment_type = :sourceFragmentType
              AND source_order = :sourceOrder
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourceFileIdAndSourceFragmentTypeAndSourceOrder(
            @Param("sourceFileId") UUID sourceFileId,
            @Param("sourceFragmentType") String sourceFragmentType,
            @Param("sourceOrder") Integer sourceOrder);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_page_id = :sourcePageId
              AND source_fragment_type = :sourceFragmentType
              AND source_order = :sourceOrder
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourcePageIdAndSourceFragmentTypeAndSourceOrder(
            @Param("sourcePageId") UUID sourcePageId,
            @Param("sourceFragmentType") String sourceFragmentType,
            @Param("sourceOrder") Integer sourceOrder);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND source_content_hash = :sourceContentHash
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourceFileIdAndSourceContentHash(
            @Param("sourceFileId") UUID sourceFileId,
            @Param("sourceContentHash") String sourceContentHash);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_file_id = :sourceFileId
              AND source_content_hash = :sourceContentHash
              AND decomposition_category_key = :categoryKey
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourceFileIdAndSourceContentHashAndCategoryKey(
            @Param("sourceFileId") UUID sourceFileId,
            @Param("sourceContentHash") String sourceContentHash,
            @Param("categoryKey") String categoryKey);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_page_id = :sourcePageId
              AND source_content_hash = :sourceContentHash
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourcePageIdAndSourceContentHash(
            @Param("sourcePageId") UUID sourcePageId,
            @Param("sourceContentHash") String sourceContentHash);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE source_page_id = :sourcePageId
              AND source_content_hash = :sourceContentHash
              AND decomposition_category_key = :categoryKey
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<KnowledgePage> findLatestBySourcePageIdAndSourceContentHashAndCategoryKey(
            @Param("sourcePageId") UUID sourcePageId,
            @Param("sourceContentHash") String sourceContentHash,
            @Param("categoryKey") String categoryKey);

    @Query("""
            SELECT * FROM knowledge_pages
            WHERE decomposition_run_id = :decompositionRunId
            ORDER BY COALESCE(source_order, 0) ASC, title ASC
            """)
    Flux<KnowledgePage> findByDecompositionRunIdOrderBySourceOrder(
            @Param("decompositionRunId") UUID decompositionRunId);

    /**
     * Найти страницу по ID и версии
     */
    @Query("SELECT * FROM knowledge_pages WHERE id = :id AND version = :version")
    Mono<KnowledgePage> findByIdAndVersion(@Param("id") UUID id, @Param("version") Integer version);

    @Modifying
    @Query("UPDATE knowledge_pages SET space_id = :spaceId, updated_at = NOW() WHERE id = :id")
    Mono<Integer> updateSpaceId(@Param("id") UUID id, @Param("spaceId") UUID spaceId);

    @Modifying
    @Query("UPDATE knowledge_pages SET space_id = :spaceId, updated_at = NOW() WHERE source_file_id = :sourceFileId")
    Mono<Integer> updateSpaceIdBySourceFileId(@Param("sourceFileId") UUID sourceFileId, @Param("spaceId") UUID spaceId);

}
