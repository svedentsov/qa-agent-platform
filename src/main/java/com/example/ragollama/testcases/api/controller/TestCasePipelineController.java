package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.pipelines.core.domain.PipelineExecution;
import com.example.ragollama.agent.pipelines.core.service.PipelineExecutionService;
import com.example.ragollama.testcases.api.dto.PipelineDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для управления пайплайнами генерации тест-кейсов.
 */
@Slf4j
@RestController("testCasePipelineController")
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Pipeline Management", description = "API для управления пайплайнами")
public class TestCasePipelineController {

    private final PipelineExecutionService pipelineExecutionService;

    @PostMapping("/projects/{projectId}/pipelines/generate")
    @Operation(summary = "Запустить пайплайн генерации тест-кейсов")
    public Mono<ResponseEntity<PipelineExecution>> runGenerationPipeline(
            @PathVariable UUID projectId,
            @Valid @RequestBody PipelineDtos.PipelineGenerationRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        Map<String, Object> inputArgs = new HashMap<>();
        inputArgs.put("projectId", projectId);
        inputArgs.put("sourceId", request.sourceId());
        inputArgs.put("options", request.options());

        return pipelineExecutionService.startExecutionWithEvents(
                        "test-case-generation-pipeline", userName, inputArgs)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/projects/{projectId}/pipelines/enhanced-generate")
    @Operation(summary = "Запустить расширенный пайплайн с ревью")
    public Mono<ResponseEntity<PipelineExecution>> runEnhancedPipeline(
            @PathVariable UUID projectId,
            @Valid @RequestBody PipelineDtos.EnhancedPipelineRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        Map<String, Object> inputArgs = new HashMap<>();
        inputArgs.put("projectId", projectId);
        inputArgs.put("sourceId", request.sourceId());
        inputArgs.put("includeReview", request.includeReview());
        inputArgs.put("includeSimilarityCheck", request.includeSimilarityCheck());

        return pipelineExecutionService.startExecutionWithEvents(
                        "enhanced-test-case-generation-pipeline", userName, inputArgs)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/pipelines/executions/{executionId}")
    @Operation(summary = "Получить статус выполнения пайплайна")
    public Mono<ResponseEntity<PipelineExecution>> getPipelineExecution(
            @PathVariable UUID executionId) {
        return pipelineExecutionService.getExecution(executionId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/pipelines/executions/{executionId}/cancel")
    @Operation(summary = "Отменить выполнение пайплайна")
    public Mono<ResponseEntity<PipelineExecution>> cancelPipelineExecution(
            @PathVariable UUID executionId) {
        return pipelineExecutionService.cancelExecution(executionId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/projects/{projectId}/pipelines/executions")
    @Operation(summary = "Получить историю запусков пайплайнов проекта")
    public Flux<PipelineExecution> getProjectPipelineExecutions(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "10") int limit) {
        return pipelineExecutionService.getExecutionsForProject(projectId, limit);
    }
}