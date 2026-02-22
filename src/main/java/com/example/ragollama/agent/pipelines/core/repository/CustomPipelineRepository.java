package com.example.ragollama.agent.pipelines.core.repository;

import com.example.ragollama.agent.pipelines.core.domain.CustomPipeline;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для пользовательских пайплайнов.
 */
@Repository
public interface CustomPipelineRepository extends R2dbcRepository<CustomPipeline, UUID> {

    /**
     * Найти пайплайн по имени.
     */
    Mono<CustomPipeline> findByName(String name);

    /**
     * Проверить существование по имени.
     */
    Mono<Boolean> existsByName(String name);

    /**
     * Найти все шаблоны.
     */
    Flux<CustomPipeline> findByIsTemplateTrueOrderByCreatedAtDesc();

    /**
     * Найти по создателю.
     */
    Flux<CustomPipeline> findByCreatedByOrderByCreatedAtDesc(String createdBy, Pageable pageable);

    /**
     * Найти по тегу (JSONB contains).
     */
    @Query("SELECT * FROM custom_pipelines WHERE tags::jsonb @> :tag::jsonb ORDER BY created_at DESC")
    Flux<CustomPipeline> findByTag(String tag, Pageable pageable);

    /**
     * Получить все пользовательские пайплайны (не шаблоны).
     */
    Flux<CustomPipeline> findByIsTemplateFalseOrderByCreatedAtDesc(Pageable pageable);
}
