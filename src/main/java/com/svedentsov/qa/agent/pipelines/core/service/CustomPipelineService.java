package com.svedentsov.qa.agent.pipelines.core.service;

import com.svedentsov.qa.agent.pipelines.core.domain.CustomPipeline;
import com.svedentsov.qa.agent.pipelines.core.repository.CustomPipelineRepository;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Сервис для управления пользовательскими пайплайнами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomPipelineService {

    private final CustomPipelineRepository repository;
    private final AgentRegistryService agentRegistry;
    private final SecurityContextAccessor securityContextAccessor;

    /**
     * Создать новый пайплайн.
     */
    public Mono<CustomPipeline> createPipeline(CustomPipeline pipeline) {
        return securityContextAccessor.resolveActor(pipeline == null ? null : pipeline.getCreatedBy())
                .flatMap(actor -> {
                    pipeline.setId(UUID.randomUUID());
                    pipeline.setCreatedBy(actor);
                    pipeline.setCreatedAt(Instant.now());
                    pipeline.setUpdatedAt(Instant.now());
                    if (pipeline.getIsTemplate() == null) {
                        pipeline.setIsTemplate(false);
                    }

                    return repository.existsByName(pipeline.getName())
                            .flatMap(exists -> {
                                if (exists) {
                                    return Mono.error(new IllegalArgumentException(
                                            "Пайплайн с именем '" + pipeline.getName() + "' уже существует"));
                                }
                                return validateAndSave(pipeline);
                            });
                });
    }

    /**
     * Обновить пайплайн.
     */
    public Mono<CustomPipeline> updatePipeline(UUID id, CustomPipeline updates) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Пайплайн не найден")))
                .flatMap(existing -> {
                    existing.setDescription(updates.getDescription());
                    existing.setStages(updates.getStages());
                    existing.setTags(updates.getTags());
                    existing.setIsTemplate(updates.getIsTemplate());
                    existing.setUpdatedAt(Instant.now());
                    return validateAndSave(existing);
                });
    }

    /**
     * Удалить пайплайн.
     */
    public Mono<Void> deletePipeline(UUID id) {
        return repository.deleteById(id)
                .doOnSuccess(v -> log.info("Deleted pipeline: {}", id));
    }

    /**
     * Получить пайплайн по ID.
     */
    public Mono<CustomPipeline> getPipeline(UUID id) {
        return repository.findById(id);
    }

    /**
     * Получить пайплайн по имени.
     */
    public Mono<CustomPipeline> getPipelineByName(String name) {
        return repository.findByName(name);
    }

    /**
     * Получить все пользовательские пайплайны.
     */
    public Flux<CustomPipeline> getAllCustomPipelines(int page, int size) {
        return repository.findByIsTemplateFalseOrderByCreatedAtDesc(PageRequest.of(page, size));
    }

    /**
     * Получить все шаблоны.
     */
    public Flux<CustomPipeline> getTemplates() {
        return repository.findByIsTemplateTrueOrderByCreatedAtDesc();
    }

    /**
     * Создать пайплайн из шаблона.
     */
    public Mono<CustomPipeline> createFromTemplate(UUID templateId, String newName, String createdBy) {
        return securityContextAccessor.resolveActor(createdBy)
            .flatMap(actor -> repository.findById(templateId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Шаблон не найден")))
                .flatMap(template -> {
                    CustomPipeline newPipeline = CustomPipeline.builder()
                            .id(UUID.randomUUID())
                            .name(newName)
                            .description(template.getDescription())
                            .stages(deepCopyStages(template.getStages()))
                            .createdBy(actor)
                            .isTemplate(false)
                            .tags(template.getTags())
                            .createdAt(Instant.now())
                            .updatedAt(Instant.now())
                            .build();

                    return repository.existsByName(newName)
                            .flatMap(exists -> {
                                if (exists) {
                                    return Mono.error(new IllegalArgumentException(
                                            "Пайплайн с именем '" + newName + "' уже существует"));
                                }
                                return repository.save(newPipeline);
                            });
                }));
    }

    /**
     * Валидация и сохранение.
     */
    private Mono<CustomPipeline> validateAndSave(CustomPipeline pipeline) {
        // Валидация агентов
        if (pipeline.getStages() == null || pipeline.getStages().isEmpty()) {
            return Mono.error(new IllegalArgumentException("Пайплайн должен содержать хотя бы один этап"));
        }

        for (CustomPipeline.PipelineStageConfig stage : pipeline.getStages()) {
            if (stage.getAgents() == null || stage.getAgents().isEmpty()) {
                return Mono.error(new IllegalArgumentException(
                        "Этап " + stage.getOrder() + " должен содержать хотя бы одного агента"));
            }

            for (CustomPipeline.AgentConfig agent : stage.getAgents()) {
                if (agent.getAgentName() == null || agent.getAgentName().isBlank()) {
                    return Mono.error(new IllegalArgumentException("Имя агента не может быть пустым"));
                }
            }
        }

        return repository.save(pipeline)
                .doOnNext(saved -> log.info("Saved pipeline: {} with {} stages",
                        saved.getName(), saved.getStages().size()));
    }

    /**
     * Глубокое копирование этапов.
     */
    private List<CustomPipeline.PipelineStageConfig> deepCopyStages(
            List<CustomPipeline.PipelineStageConfig> stages) {
        if (stages == null) return new ArrayList<>();

        return stages.stream()
                .map(stage -> CustomPipeline.PipelineStageConfig.builder()
                        .order(stage.getOrder())
                        .parallel(stage.isParallel())
                        .agents(stage.getAgents() == null ? new ArrayList<>() :
                                stage.getAgents().stream()
                                        .map(agent -> CustomPipeline.AgentConfig.builder()
                                                .agentName(agent.getAgentName())
                                                .description(agent.getDescription())
                                                .required(agent.isRequired())
                                                .build())
                                        .toList())
                        .build())
                .toList();
    }
}
