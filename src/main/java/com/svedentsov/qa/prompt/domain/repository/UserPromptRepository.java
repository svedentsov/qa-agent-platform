package com.svedentsov.qa.prompt.domain.repository;

import com.svedentsov.qa.prompt.domain.entity.UserPrompt;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с пользовательскими промптами.
 */
@Repository
public interface UserPromptRepository extends R2dbcRepository<UserPrompt, UUID> {

    /**
     * Находит все промпты пользователя.
     */
    Flux<UserPrompt> findByUserIdOrderByUpdatedAtDesc(String userId);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE user_id = :userId OR is_system_template = TRUE
            ORDER BY updated_at DESC
            """)
    Flux<UserPrompt> findVisibleByUserIdOrderByUpdatedAtDesc(@Param("userId") String userId);

    /**
     * Находит промпты пользователя по категории.
     */
    Flux<UserPrompt> findByUserIdAndCategoryIdOrderByUpdatedAtDesc(String userId, UUID categoryId);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE category_id = :categoryId
              AND (user_id = :userId OR is_system_template = TRUE)
            ORDER BY updated_at DESC
            """)
    Flux<UserPrompt> findVisibleByUserIdAndCategoryIdOrderByUpdatedAtDesc(
            @Param("userId") String userId,
            @Param("categoryId") UUID categoryId);

    /**
     * Находит промпт по ID и пользователю.
     */
    Mono<UserPrompt> findByIdAndUserId(UUID id, String userId);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE id = :id
              AND (user_id = :userId OR is_system_template = TRUE)
            LIMIT 1
            """)
    Mono<UserPrompt> findReadableByIdAndUserId(@Param("id") UUID id, @Param("userId") String userId);

    /**
     * Проверяет существование промпта у пользователя.
     */
    Mono<Boolean> existsByIdAndUserId(UUID id, String userId);

    /**
     * Удаляет промпт по ID и пользователю.
     */
    Mono<Void> deleteByIdAndUserId(UUID id, String userId);

    /**
     * Ищет промпты по названию (частичное совпадение).
     */
    Flux<UserPrompt> findByUserIdAndNameContainingIgnoreCaseOrderByUpdatedAtDesc(String userId, String name);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE (user_id = :userId OR is_system_template = TRUE)
              AND (
                LOWER(name) LIKE LOWER(CONCAT('%', :query, '%'))
                OR LOWER(COALESCE(description, '')) LIKE LOWER(CONCAT('%', :query, '%'))
                OR LOWER(content) LIKE LOWER(CONCAT('%', :query, '%'))
              )
            ORDER BY updated_at DESC
            """)
    Flux<UserPrompt> searchVisibleByUserId(@Param("userId") String userId, @Param("query") String query);

    /**
     * Подсчитывает количество промптов пользователя.
     */
    Mono<Long> countByUserId(String userId);

    /**
     * Подсчитывает количество промптов пользователя в категории.
     */
    Mono<Long> countByUserIdAndCategoryId(String userId, UUID categoryId);

    @Query("""
            SELECT COUNT(*)
            FROM user_prompts
            WHERE category_id = :categoryId
              AND (user_id = :userId OR is_system_template = TRUE)
            """)
    Mono<Long> countVisibleByUserIdAndCategoryId(@Param("userId") String userId, @Param("categoryId") UUID categoryId);

    /**
     * Находит самые используемые промпты пользователя.
     */
    Flux<UserPrompt> findTop10ByUserIdOrderByUsageCountDesc(String userId);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE user_id = :userId OR is_system_template = TRUE
            ORDER BY usage_count DESC, updated_at DESC
            LIMIT 10
            """)
    Flux<UserPrompt> findTop10VisibleByUserIdOrderByUsageCountDesc(@Param("userId") String userId);

    /**
     * Находит промпт по имени и пользователю.
     */
    Mono<UserPrompt> findByUserIdAndName(String userId, String name);

    @Query("""
            SELECT *
            FROM user_prompts
            WHERE name = :name
              AND (user_id = :userId OR is_system_template = TRUE)
            ORDER BY is_system_template ASC, updated_at DESC
            LIMIT 1
            """)
    Mono<UserPrompt> findReadableByUserIdAndName(@Param("userId") String userId, @Param("name") String name);
}
