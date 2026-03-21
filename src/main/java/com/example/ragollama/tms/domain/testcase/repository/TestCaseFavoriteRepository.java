package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseFavorite;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с избранными тест-кейсами.
 */
@Repository
public interface TestCaseFavoriteRepository extends R2dbcRepository<TestCaseFavorite, UUID> {

    /**
     * Найти все избранные тест-кейсы пользователя.
     */
    Flux<TestCaseFavorite> findByUserId(String userId);

    /**
     * Найти избранные тест-кейсы пользователя в проекте.
     */
    @Query("""
            SELECT f.* FROM test_case_favorites f
            JOIN test_cases tc ON f.test_case_id = tc.id
            WHERE f.user_id = :userId AND tc.project_id = :projectId
            ORDER BY f.created_at DESC
            """)
    Flux<TestCaseFavorite> findByUserIdAndProjectId(String userId, UUID projectId);

    /**
     * Проверить, добавлен ли тест-кейс в избранное.
     */
    Mono<Boolean> existsByTestCaseIdAndUserId(UUID testCaseId, String userId);

    /**
     * Найти запись избранного.
     */
    Mono<TestCaseFavorite> findByTestCaseIdAndUserId(UUID testCaseId, String userId);

    /**
     * Удалить из избранного.
     */
    Mono<Integer> deleteByTestCaseIdAndUserId(UUID testCaseId, String userId);

    /**
     * Подсчитать избранное для тест-кейса.
     */
    Mono<Long> countByTestCaseId(UUID testCaseId);

    /**
     * Получить ID избранных тест-кейсов пользователя.
     */
    @Query("SELECT test_case_id FROM test_case_favorites WHERE user_id = :userId")
    Flux<UUID> findTestCaseIdsByUserId(String userId);
}