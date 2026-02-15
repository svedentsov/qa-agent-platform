package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCase;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseRepository extends R2dbcRepository<TestCase, UUID> {

    Flux<TestCase> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<TestCase> findAllByChecklistDraftIdOrderByCreatedAtAsc(UUID draftId);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, TestCase.TestCaseStatus status);

    Mono<Long> countByProjectId(UUID projectId);

    Mono<TestCase> findByTitleAndProjectId(String title, UUID projectId);

    // FTS Queries
    // Используем websearch_to_tsquery для более естественного поиска
    @Query("""
            SELECT * FROM test_cases 
            WHERE search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :query)) DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<TestCase> searchByText(@Param("query") String query, @Param("limit") int limit, @Param("offset") int offset);

    @Query("SELECT COUNT(*) FROM test_cases WHERE search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)")
    Mono<Long> countSearchByText(@Param("query") String query);

    @Query("""
            SELECT * FROM test_cases 
            WHERE project_id = :projectId
            AND search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :query)) DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<TestCase> searchByTextInProject(@Param("projectId") UUID projectId, @Param("query") String query,
                                         @Param("limit") int limit, @Param("offset") int offset);

    @Query("SELECT COUNT(*) FROM test_cases WHERE project_id = :projectId AND search_vector @@ websearch_to_tsquery('public.russian_nostop', :query)")
    Mono<Long> countSearchByTextInProject(@Param("projectId") UUID projectId, @Param("query") String query);

    // Filtered Queries
    @Query("""
            SELECT * FROM test_cases 
            WHERE (:projectId IS NULL OR project_id = :projectId)
            AND (:statuses IS NULL OR status = ANY(:statuses))
            AND (:types IS NULL OR type = ANY(:types))
            AND (:priorities IS NULL OR priority = ANY(:priorities))
            AND (:automated IS NULL OR automated = :automated)
            AND (:searchText IS NULL OR search_vector @@ websearch_to_tsquery('public.russian_nostop', :searchText))
            ORDER BY 
                CASE WHEN :searchText IS NOT NULL THEN ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :searchText)) ELSE NULL END DESC,
                created_at DESC
            LIMIT :limit OFFSET :offset
            """)
    Flux<TestCase> searchWithFilters(
            @Param("projectId") UUID projectId,
            @Param("statuses") String[] statuses,
            @Param("types") String[] types,
            @Param("priorities") String[] priorities,
            @Param("automated") Boolean automated,
            @Param("searchText") String searchText,
            @Param("limit") int limit,
            @Param("offset") int offset
    );

    @Query("""
            SELECT COUNT(*) FROM test_cases 
            WHERE (:projectId IS NULL OR project_id = :projectId)
            AND (:statuses IS NULL OR status = ANY(:statuses))
            AND (:types IS NULL OR type = ANY(:types))
            AND (:priorities IS NULL OR priority = ANY(:priorities))
            AND (:automated IS NULL OR automated = :automated)
            AND (:searchText IS NULL OR search_vector @@ websearch_to_tsquery('public.russian_nostop', :searchText))
            """)
    Mono<Long> countWithFilters(
            @Param("projectId") UUID projectId,
            @Param("statuses") String[] statuses,
            @Param("types") String[] types,
            @Param("priorities") String[] priorities,
            @Param("automated") Boolean automated,
            @Param("searchText") String searchText
    );

    // Tags Queries
    // Исправлено: убрано приведение ::jsonb, т.к. колонка уже jsonb
    @Query("SELECT * FROM test_cases WHERE tags ?| :tags ORDER BY created_at DESC LIMIT :limit OFFSET :offset")
    Flux<TestCase> findByTags(@Param("tags") String[] tags, @Param("limit") int limit, @Param("offset") int offset);

    @Query("SELECT COUNT(*) FROM test_cases WHERE tags ?| :tags")
    Mono<Long> countByTagsGlobal(@Param("tags") String[] tags);

    @Query("""
            SELECT * FROM test_cases 
            WHERE project_id = :projectId AND id != :excludeId
            AND search_vector @@ websearch_to_tsquery('public.russian_nostop', :textQuery)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('public.russian_nostop', :textQuery)) DESC
            LIMIT :limit
            """)
    Flux<TestCase> findSimilarByText(
            @Param("projectId") UUID projectId,
            @Param("textQuery") String textQuery,
            @Param("excludeId") UUID excludeId,
            @Param("limit") int limit
    );

    @Query("SELECT * FROM test_cases WHERE project_id = :projectId AND tags ?| :tags ORDER BY created_at DESC LIMIT :limit OFFSET :offset")
    Flux<TestCase> findByProjectIdAndTags(@Param("projectId") UUID projectId, @Param("tags") String[] tags, @Param("limit") int limit, @Param("offset") int offset);

    @Query("SELECT COUNT(*) FROM test_cases WHERE project_id = :projectId AND tags ?| :tags")
    Mono<Long> countByProjectIdAndTags(@Param("projectId") UUID projectId, @Param("tags") String[] tags);
}
