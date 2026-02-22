package com.example.ragollama.agent.pipelines.core.api;

import com.example.ragollama.agent.pipelines.core.domain.CustomPipeline;
import com.example.ragollama.agent.pipelines.core.service.CustomPipelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST API для управления пользовательскими пайплайнами.
 */
@RestController
@RequestMapping("/api/v1/pipelines/custom")
@RequiredArgsConstructor
@Tag(name = "Custom Pipelines", description = "API для конструктора пайплайнов")
public class CustomPipelineController {

    private final CustomPipelineService service;

    @GetMapping
    @Operation(summary = "Получить все пользовательские пайплайны")
    public Flux<CustomPipeline> getAllCustomPipelines(
            @Parameter(description = "Номер страницы")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Размер страницы")
            @RequestParam(defaultValue = "20") int size) {
        return service.getAllCustomPipelines(page, size);
    }

    @GetMapping("/templates")
    @Operation(summary = "Получить все шаблоны пайплайнов")
    public Flux<CustomPipeline> getTemplates() {
        return service.getTemplates();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить пайплайн по ID")
    public Mono<CustomPipeline> getPipeline(
            @Parameter(description = "ID пайплайна")
            @PathVariable UUID id) {
        return service.getPipeline(id);
    }

    @GetMapping("/by-name/{name}")
    @Operation(summary = "Получить пайплайн по имени")
    public Mono<CustomPipeline> getPipelineByName(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String name) {
        return service.getPipelineByName(name);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новый пайплайн")
    public Mono<CustomPipeline> createPipeline(
            @RequestBody @Valid CustomPipeline pipeline) {
        return service.createPipeline(pipeline);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить пайплайн")
    public Mono<CustomPipeline> updatePipeline(
            @Parameter(description = "ID пайплайна")
            @PathVariable UUID id,
            @RequestBody @Valid CustomPipeline pipeline) {
        return service.updatePipeline(id, pipeline);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить пайплайн")
    public Mono<Void> deletePipeline(
            @Parameter(description = "ID пайплайна")
            @PathVariable UUID id) {
        return service.deletePipeline(id);
    }

    @PostMapping("/from-template/{templateId}")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать пайплайн из шаблона")
    public Mono<CustomPipeline> createFromTemplate(
            @Parameter(description = "ID шаблона")
            @PathVariable UUID templateId,
            @RequestBody @Valid CreateFromTemplateRequest request) {
        return service.createFromTemplate(templateId, request.name(), request.createdBy());
    }

    /**
     * Запрос на создание пайплайна из шаблона.
     */
    public record CreateFromTemplateRequest(
            @NotBlank(message = "Name must not be blank")
            String name,
            String createdBy
    ) {}
}
