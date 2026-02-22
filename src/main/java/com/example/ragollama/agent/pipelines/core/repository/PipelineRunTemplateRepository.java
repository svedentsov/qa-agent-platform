package com.example.ragollama.agent.pipelines.core.repository;

import com.example.ragollama.agent.pipelines.core.domain.PipelineRunTemplate;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для шаблонов запуска пайплайнов.
 */
@Repository
public interface PipelineRunTemplateRepository extends R2dbcRepository<PipelineRunTemplate, UUID> {

    /**
     * Найти все шаблоны для пайплайна.
     */
    Flux<PipelineRunTemplate> findByPipelineNameOrderByCreatedAtDesc(String pipelineName);

    /**
     * Найти шаблон по имени пайплайна и имени шаблона.
     */
    Mono<PipelineRunTemplate> findByPipelineNameAndTemplateName(String pipelineName, String templateName);

    /**
     * Найти шаблон по умолчанию для пайплайна.
     */
    Mono<PipelineRunTemplate> findByPipelineNameAndIsDefaultTrue(String pipelineName);

    /**
     * Проверить существование шаблона.
     */
    Mono<Boolean> existsByPipelineNameAndTemplateName(String pipelineName, String templateName);

    /**
     * Удалить все шаблоны пайплайна.
     */
    Mono<Void> deleteByPipelineName(String pipelineName);
}
