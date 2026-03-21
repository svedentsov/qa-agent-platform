package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.TestCaseSavedFilter;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с сохранёнными фильтрами.
 */
@Repository
public interface TestCaseSavedFilterRepository extends R2dbcRepository<TestCaseSavedFilter, UUID> {

    /**
     * Найти все фильтры пользователя.
     */
    Flux<TestCaseSavedFilter> findByUserId(String userId);

    /**
     * Найти фильтры пользователя в проекте.
     */
    Flux<TestCaseSavedFilter> findByProjectIdAndUserId(UUID projectId, String userId);

    /**
     * Найти публичные фильтры проекта.
     */
    Flux<TestCaseSavedFilter> findByProjectIdAndIsPublicTrue(UUID projectId);

    /**
     * Найти все доступные фильтры (пользователя и публичные).
     */
    @Query("""
            SELECT * FROM test_case_saved_filters
            WHERE (user_id = :userId OR is_public = true)
            AND (project_id = :projectId OR project_id IS NULL)
            ORDER BY created_at DESC
            """)
    Flux<TestCaseSavedFilter> findAvailableFilters(UUID projectId, String userId);

    /**
     * Удалить фильтр по ID и пользователю.
     */
    Mono<Integer> deleteByIdAndUserId(UUID id, String userId);
}