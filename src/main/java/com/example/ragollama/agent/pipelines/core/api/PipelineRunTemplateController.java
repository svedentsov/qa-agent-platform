package com.example.ragollama.agent.pipelines.core.api;

import com.example.ragollama.agent.pipelines.core.domain.PipelineRunTemplate;
import com.example.ragollama.agent.pipelines.core.service.PipelineRunTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST API для работы с шаблонами запуска пайплайнов.
 */
@RestController
@RequestMapping("/api/v1/pipelines")
@RequiredArgsConstructor
@Tag(name = "Pipeline Run Templates", description = "API для шаблонов запуска пайплайнов")
public class PipelineRunTemplateController {

    private final PipelineRunTemplateService service;

    @GetMapping("/{pipelineName}/templates")
    @Operation(summary = "Получить все шаблоны для пайплайна")
    public Flux<PipelineRunTemplate> getTemplates(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String pipelineName) {
        return service.getTemplatesForPipeline(pipelineName);
    }

    @GetMapping("/{pipelineName}/templates/default")
    @Operation(summary = "Получить шаблон по умолчанию")
    public Mono<PipelineRunTemplate> getDefaultTemplate(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String pipelineName) {
        return service.getDefaultTemplate(pipelineName);
    }

    @GetMapping("/{pipelineName}/templates/{templateName}")
    @Operation(summary = "Получить шаблон по имени")
    public Mono<PipelineRunTemplate> getTemplateByName(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String pipelineName,
            @Parameter(description = "Имя шаблона")
            @PathVariable String templateName) {
        return service.getTemplateByName(pipelineName, templateName);
    }

    @GetMapping("/templates/{id}")
    @Operation(summary = "Получить шаблон по ID")
    public Mono<PipelineRunTemplate> getTemplate(
            @Parameter(description = "ID шаблона")
            @PathVariable UUID id) {
        return service.getTemplate(id);
    }

    @PostMapping("/{pipelineName}/templates")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новый шаблон")
    public Mono<PipelineRunTemplate> createTemplate(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String pipelineName,
            @RequestBody @Valid PipelineRunTemplate template) {
        template.setPipelineName(pipelineName);
        return service.createTemplate(template);
    }

    @PutMapping("/templates/{id}")
    @Operation(summary = "Обновить шаблон")
    public Mono<PipelineRunTemplate> updateTemplate(
            @Parameter(description = "ID шаблона")
            @PathVariable UUID id,
            @RequestBody @Valid PipelineRunTemplate template) {
        return service.updateTemplate(id, template);
    }

    @DeleteMapping("/templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить шаблон")
    public Mono<Void> deleteTemplate(
            @Parameter(description = "ID шаблона")
            @PathVariable UUID id) {
        return service.deleteTemplate(id);
    }
}
