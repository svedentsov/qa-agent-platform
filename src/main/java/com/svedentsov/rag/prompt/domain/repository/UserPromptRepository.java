package com.svedentsov.rag.prompt.domain.repository;

import com.svedentsov.rag.prompt.domain.entity.UserPrompt;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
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

    /**
     * Находит промпты пользователя по категории.
     */
    Flux<UserPrompt> findByUserIdAndCategoryIdOrderByUpdatedAtDesc(String userId, UUID categoryId);

    /**
     * Находит промпт по ID и пользователю.
     */
    Mono<UserPrompt> findByIdAndUserId(UUID id, String userId);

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

    /**
     * Подсчитывает количество промптов пользователя.
     */
    Mono<Long> countByUserId(String userId);

    /**
     * Находит самые используемые промпты пользователя.
     */
    Flux<UserPrompt> findTop10ByUserIdOrderByUsageCountDesc(String userId);

    /**
     * Находит промпт по имени и пользователю.
     */
    Mono<UserPrompt> findByUserIdAndName(String userId, String name);
}