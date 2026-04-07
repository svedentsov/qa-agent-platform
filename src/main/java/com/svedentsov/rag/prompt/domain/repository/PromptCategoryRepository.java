package com.svedentsov.rag.prompt.domain.repository;

import com.svedentsov.rag.prompt.domain.entity.PromptCategory;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с категориями промптов.
 */
@Repository
public interface PromptCategoryRepository extends R2dbcRepository<PromptCategory, UUID> {

    /**
     * Находит все системные категории.
     */
    Flux<PromptCategory> findByIsSystemTrueOrderBySortOrderAsc();

    /**
     * Находит все категории пользователя.
     */
    Flux<PromptCategory> findByUserIdOrderBySortOrderAsc(String userId);

    /**
     * Находит все доступные категории для пользователя (системные + пользовательские).
     */
    Flux<PromptCategory> findByUserIdOrIsSystemTrueOrderBySortOrderAsc(String userId);

    /**
     * Находит категорию по коду (для системных категорий).
     */
    Mono<PromptCategory> findByCode(String code);

    /**
     * Проверяет существование категории у пользователя.
     */
    Mono<Boolean> existsByIdAndUserId(UUID id, String userId);

    /**
     * Находит категорию по ID и пользователю.
     */
    Mono<PromptCategory> findByIdAndUserId(UUID id, String userId);

    /**
     * Удаляет категорию пользователя по ID.
     */
    Mono<Void> deleteByIdAndUserId(UUID id, String userId);
}