package com.example.ragollama.agent.pipelines.core.service;

import com.example.ragollama.agent.pipelines.core.domain.PipelineRunTemplate;
import com.example.ragollama.agent.pipelines.core.repository.PipelineRunTemplateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Сервис для работы с шаблонами запуска пайплайнов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PipelineRunTemplateService {

    private final PipelineRunTemplateRepository repository;

    /**
     * Создать новый шаблон.
     */
    public Mono<PipelineRunTemplate> createTemplate(PipelineRunTemplate template) {
        template.setId(UUID.randomUUID());
        template.setCreatedAt(Instant.now());
        template.setUpdatedAt(Instant.now());
        if (template.getIsDefault() == null) {
            template.setIsDefault(false);
        }

        return repository.existsByPipelineNameAndTemplateName(
                template.getPipelineName(), template.getTemplateName())
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(new IllegalArgumentException(
                                "Шаблон '" + template.getTemplateName() + "' уже существует для этого пайплайна"));
                    }

                    // Если это шаблон по умолчанию, снимаем флаг с других
                    if (Boolean.TRUE.equals(template.getIsDefault())) {
                        return setDefaultAndSave(template);
                    }
                    return repository.save(template);
                })
                .doOnNext(saved -> log.info("Created template: {} for pipeline: {}", 
                        saved.getTemplateName(), saved.getPipelineName()));
    }

    /**
     * Обновить шаблон.
     */
    public Mono<PipelineRunTemplate> updateTemplate(UUID id, PipelineRunTemplate updates) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Шаблон не найден")))
                .flatMap(existing -> {
                    existing.setDescription(updates.getDescription());
                    existing.setArguments(updates.getArguments());
                    existing.setIsDefault(updates.getIsDefault());
                    existing.setUpdatedAt(Instant.now());

                    if (Boolean.TRUE.equals(updates.getIsDefault())) {
                        return setDefaultAndSave(existing);
                    }
                    return repository.save(existing);
                });
    }

    /**
     * Установить шаблон как default (снять флаг с других).
     */
    private Mono<PipelineRunTemplate> setDefaultAndSave(PipelineRunTemplate template) {
        return repository.findByPipelineNameAndIsDefaultTrue(template.getPipelineName())
                .flatMap(currentDefault -> {
                    currentDefault.setIsDefault(false);
                    currentDefault.setUpdatedAt(Instant.now());
                    return repository.save(currentDefault);
                })
                .then(repository.save(template));
    }

    /**
     * Удалить шаблон.
     */
    public Mono<Void> deleteTemplate(UUID id) {
        return repository.deleteById(id)
                .doOnSuccess(v -> log.info("Deleted template: {}", id));
    }

    /**
     * Получить шаблон по ID.
     */
    public Mono<PipelineRunTemplate> getTemplate(UUID id) {
        return repository.findById(id);
    }

    /**
     * Получить все шаблоны для пайплайна.
     */
    public Flux<PipelineRunTemplate> getTemplatesForPipeline(String pipelineName) {
        return repository.findByPipelineNameOrderByCreatedAtDesc(pipelineName);
    }

    /**
     * Получить шаблон по умолчанию.
     */
    public Mono<PipelineRunTemplate> getDefaultTemplate(String pipelineName) {
        return repository.findByPipelineNameAndIsDefaultTrue(pipelineName);
    }

    /**
     * Получить шаблон по имени.
     */
    public Mono<PipelineRunTemplate> getTemplateByName(String pipelineName, String templateName) {
        return repository.findByPipelineNameAndTemplateName(pipelineName, templateName);
    }
}
