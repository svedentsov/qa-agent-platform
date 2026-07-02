package com.svedentsov.qa.agent.pipelines.core;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Сервис для работы с пайплайнами (конвейерами) агентов.
 * Позволяет получать информацию о зарегистрированных пайплайнах и их структуре.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PipelineRegistryService {

    private final Map<String, AgentPipeline> pipelineMap = new ConcurrentHashMap<>();

    /**
     * Регистрирует пайплайн.
     */
    public void register(AgentPipeline pipeline) {
        Objects.requireNonNull(pipeline, "Pipeline must not be null");
        String name = pipeline.getName();

        if (pipelineMap.containsKey(name)) {
            log.warn("Overwriting existing pipeline registration: {}", name);
        }

        pipelineMap.put(name, pipeline);
    }

    /**
     * Получить пайплайн по имени.
     */
    public Optional<AgentPipeline> getPipeline(String name) {
        return Optional.ofNullable(pipelineMap.get(name));
    }

    /**
     * Получить все зарегистрированные пайплайны.
     */
    public Collection<PipelineDefinition> getAllPipelines() {
        return pipelineMap.values().stream()
                .map(this::toDefinition)
                .sorted(Comparator.comparing(PipelineDefinition::name))
                .collect(Collectors.toList());
    }

    /**
     * Получить определения всех пайплайнов.
     */
    public Map<String, PipelineDefinition> getPipelineDefinitions() {
        return pipelineMap.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> toDefinition(e.getValue())
                ));
    }

    /**
     * Получить структуру пайплайна (список агентов по этапам).
     */
    public Optional<List<List<String>>> getPipelineStructure(String name) {
        return getPipeline(name)
                .map(pipeline -> pipeline.getStages().stream()
                        .map(stage -> stage.stream()
                                .map(QaAgent::getName)
                                .collect(Collectors.toList()))
                        .collect(Collectors.toList()));
    }

    /**
     * Проверить существование пайплайна.
     */
    public boolean exists(String name) {
        return pipelineMap.containsKey(name);
    }

    /**
     * Получить количество зарегистрированных пайплайнов.
     */
    public int count() {
        return pipelineMap.size();
    }

    /**
     * Преобразовать пайплайн в определение для API.
     */
    private PipelineDefinition toDefinition(AgentPipeline pipeline) {
        List<PipelineStage> stages = pipeline.getStages().stream()
                .map(stage -> new PipelineStage(
                        stage.stream().map(QaAgent::getName).collect(Collectors.toList()),
                        stage.size() > 1
                ))
                .collect(Collectors.toList());

        // Собираем описание из описаний агентов первого этапа
        String description = pipeline.getStages().stream()
                .flatMap(List::stream)
                .findFirst()
                .map(QaAgent::getDescription)
                .orElse("Пайплайн: " + pipeline.getName());

        return new PipelineDefinition(pipeline.getName(), description, stages, pipeline.requiresApproval());
    }

    /**
     * Определение пайплайна для API.
     */
    public record PipelineDefinition(
            String name,
            String description,
            List<PipelineStage> stages,
            boolean requiresApproval
    ) {

        public PipelineDefinition(String name, String description, List<PipelineStage> stages) {
            this(name, description, stages, false);
        }
    }

    /**
     * Этап пайплайна.
     */
    public record PipelineStage(
            List<String> agents,
            boolean parallel
    ) {
    }
}
