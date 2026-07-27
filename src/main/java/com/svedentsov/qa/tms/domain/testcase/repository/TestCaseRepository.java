package com.svedentsov.qa.tms.domain.testcase.repository;

import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseRepository extends R2dbcRepository<TestCase, UUID> {

    interface ProjectStatusCount {
        UUID getProjectId();

        String getStatus();

        Long getTotal();
    }

    Flux<TestCase> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<TestCase> findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(UUID projectId, TestCaseStatus status);

    Flux<TestCase> findAllByStatusNotOrderByCreatedAtDesc(TestCaseStatus status);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, TestCaseStatus status);

    Mono<Long> countByProjectId(UUID projectId);

    @Query("""
            SELECT project_id, status, COUNT(*) AS total
            FROM test_cases
            WHERE project_id = ANY(:projectIds)
            GROUP BY project_id, status
            """)
    Flux<ProjectStatusCount> countByProjectIdsGroupedByStatus(@Param("projectIds") UUID[] projectIds);

    Mono<TestCase> findByTitleAndProjectId(String title, UUID projectId);

    Mono<TestCase> findByAgentCreationTurnId(UUID agentCreationTurnId);

    @Query("""
            SELECT *
            FROM test_cases
            WHERE lower(title) = lower(:title)
            ORDER BY updated_at DESC NULLS LAST, created_at DESC NULLS LAST
            LIMIT :limit
            """)
    Flux<TestCase> findByTitleCaseInsensitive(@Param("title") String title, @Param("limit") int limit);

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

    // Analytics Queries
    @Query("SELECT COUNT(*) FROM test_cases WHERE project_id = :projectId AND automated = true")
    Mono<Long> countAutomatedByProjectId(@Param("projectId") UUID projectId);

    // Source-based Queries
    Flux<TestCase> findAllBySourceIdOrderByCreatedAtDesc(UUID sourceId);

    @Query("SELECT COUNT(*) FROM test_cases WHERE source_id = :sourceId")
    Mono<Long> countBySourceId(@Param("sourceId") UUID sourceId);

    /**
     * Сбрасывает прогресс детализации для указанных тест-кейсов.
     * Используется перед началом обогащения.
     *
     * @param testCaseIds список ID тест-кейсов
     * @return Flux с единицами для каждого обновлённого тест-кейса
     */
    @Query("UPDATE test_cases SET progress = 0, updated_at = NOW() WHERE id = ANY(:testCaseIds) RETURNING 1")
    Flux<Integer> resetProgressByIds(@Param("testCaseIds") UUID[] testCaseIds);
}
