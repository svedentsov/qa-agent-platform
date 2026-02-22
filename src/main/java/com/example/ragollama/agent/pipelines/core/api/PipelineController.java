package com.example.ragollama.agent.pipelines.core.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.pipelines.core.PipelineRegistryService;
import com.example.ragollama.agent.pipelines.core.PipelineRegistryService.PipelineDefinition;
import com.example.ragollama.agent.pipelines.core.domain.PipelineExecution;
import com.example.ragollama.agent.pipelines.core.repository.PipelineExecutionRepository.PipelineStats;
import com.example.ragollama.agent.pipelines.core.service.PipelineExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * REST API для работы с пайплайнами агентов.
 */
@RestController
@RequestMapping("/api/v1/pipelines")
@RequiredArgsConstructor
@Tag(name = "Pipeline Registry", description = "API для работы с пайплайнами (конвейерами) агентов")
public class PipelineController {

    private final PipelineRegistryService registryService;
    private final AgentOrchestratorService orchestratorService;
    private final PipelineExecutionService executionService;

    @GetMapping
    @Operation(summary = "Получить список всех зарегистрированных пайплайнов")
    public Flux<PipelineDefinition> listPipelines() {
        return Flux.fromIterable(registryService.getAllPipelines());
    }

    @GetMapping("/{name}")
    @Operation(summary = "Получить информацию о пайплайне по имени")
    public Mono<PipelineDefinition> getPipeline(
            @Parameter(description = "Имя пайплайна") 
            @PathVariable String name) {
        return Mono.justOrEmpty(registryService.getPipeline(name)
                .map(pipeline -> registryService.getAllPipelines().stream()
                        .filter(p -> p.name().equals(name))
                        .findFirst()
                        .orElse(null)));
    }

    @GetMapping("/{name}/structure")
    @Operation(summary = "Получить структуру пайплайна (агенты по этапам)")
    public Mono<List<List<String>>> getPipelineStructure(
            @Parameter(description = "Имя пайплайна") 
            @PathVariable String name) {
        return Mono.justOrEmpty(registryService.getPipelineStructure(name));
    }

    @PostMapping("/{name}/run")
    @Operation(summary = "Запустить пайплайн с переданными параметрами")
    public Mono<AgentResult> runPipeline(
            @Parameter(description = "Имя пайплайна") 
            @PathVariable String name,
            @RequestBody @Valid PipelineRunRequest request) {
        
        return orchestratorService.invokeAndGetFinalResult(name, new AgentContext(request.arguments()));
    }

    @GetMapping("/count")
    @Operation(summary = "Получить количество зарегистрированных пайплайнов")
    public Mono<Long> getPipelineCount() {
        return Mono.just((long) registryService.count());
    }

    // ========== Execution History Endpoints ==========

    @GetMapping("/{name}/executions")
    @Operation(summary = "Получить историю запусков пайплайна")
    public Flux<PipelineExecution> getExecutionHistory(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String name,
            @Parameter(description = "Номер страницы")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Размер страницы")
            @RequestParam(defaultValue = "20") int size) {
        return executionService.getExecutionHistory(name, page, size);
    }

    @GetMapping("/{name}/stats")
    @Operation(summary = "Получить статистику по пайплайну")
    public Mono<PipelineStats> getPipelineStats(
            @Parameter(description = "Имя пайплайна")
            @PathVariable String name) {
        return executionService.getPipelineStats(name);
    }

    @GetMapping("/executions/recent")
    @Operation(summary = "Получить последние запуски всех пайплайнов")
    public Flux<PipelineExecution> getRecentExecutions(
            @Parameter(description = "Максимальное количество")
            @RequestParam(defaultValue = "50") int limit) {
        return executionService.getRecentExecutions(limit);
    }

    @GetMapping("/executions/{executionId}")
    @Operation(summary = "Получить детали запуска пайплайна")
    public Mono<PipelineExecution> getExecution(
            @Parameter(description = "ID запуска")
            @PathVariable UUID executionId) {
        return executionService.getExecution(executionId);
    }

    @GetMapping("/executions/by-status/{status}")
    @Operation(summary = "Получить запуски по статусу")
    public Flux<PipelineExecution> getExecutionsByStatus(
            @Parameter(description = "Статус запуска")
            @PathVariable PipelineExecution.Status status,
            @Parameter(description = "Максимальное количество")
            @RequestParam(defaultValue = "50") int limit) {
        return executionService.getExecutionsByStatus(status, limit);
    }

    @GetMapping("/executions/compare")
    @Operation(summary = "Сравнить результаты двух запусков")
    public Mono<ExecutionComparison> compareExecutions(
            @Parameter(description = "ID первого запуска")
            @RequestParam UUID execution1Id,
            @Parameter(description = "ID второго запуска")
            @RequestParam UUID execution2Id) {
        
        return executionService.getExecution(execution1Id)
                .zipWith(executionService.getExecution(execution2Id))
                .map(tuple -> ExecutionComparison.from(tuple.getT1(), tuple.getT2()));
    }

    /**
     * Результат сравнения двух запусков.
     */
    public record ExecutionComparison(
            PipelineExecution execution1,
            PipelineExecution execution2,
            List<StageDiff> stageDiffs,
            Map<String, Object> outputDiff,
            long durationDiffMs
    ) {
        public static ExecutionComparison from(PipelineExecution e1, PipelineExecution e2) {
            List<StageDiff> diffs = new ArrayList<>();
            int maxStages = Math.max(
                    e1.getStageResults() != null ? e1.getStageResults().size() : 0,
                    e2.getStageResults() != null ? e2.getStageResults().size() : 0
            );
            
            for (int i = 0; i < maxStages; i++) {
                var s1 = e1.getStageResults() != null && i < e1.getStageResults().size() 
                        ? e1.getStageResults().get(i) : null;
                var s2 = e2.getStageResults() != null && i < e2.getStageResults().size() 
                        ? e2.getStageResults().get(i) : null;
                diffs.add(new StageDiff(i, 
                        s1 != null ? s1.getStatus() : null,
                        s2 != null ? s2.getStatus() : null,
                        s1 != null ? s1.getDurationMs() : null,
                        s2 != null ? s2.getDurationMs() : null
                ));
            }

            long durDiff = (e1.getDurationMs() != null ? e1.getDurationMs() : 0) -
                           (e2.getDurationMs() != null ? e2.getDurationMs() : 0);

            return new ExecutionComparison(e1, e2, diffs, 
                    computeOutputDiff(e1.getOutputResult(), e2.getOutputResult()), durDiff);
        }

        private static Map<String, Object> computeOutputDiff(Map<String, Object> o1, Map<String, Object> o2) {
            Map<String, Object> diff = new HashMap<>();
            if (o1 == null && o2 == null) return diff;
            if (o1 == null) { diff.put("only_in_2", o2); return diff; }
            if (o2 == null) { diff.put("only_in_1", o1); return diff; }
            
            Set<String> allKeys = new HashSet<>();
            allKeys.addAll(o1.keySet());
            allKeys.addAll(o2.keySet());
            
            for (String key : allKeys) {
                Object v1 = o1.get(key);
                Object v2 = o2.get(key);
                if (!Objects.equals(v1, v2)) {
                    Map<String, Object> change = new HashMap<>();
                    change.put("from", v1);
                    change.put("to", v2);
                    diff.put(key, change);
                }
            }
            return diff;
        }
    }

    public record StageDiff(
            int stageIndex,
            PipelineExecution.Status status1,
            PipelineExecution.Status status2,
            Long durationMs1,
            Long durationMs2
    ) {}

    /**
     * Запрос на запуск пайплайна.
     */
    public record PipelineRunRequest(
            @NotBlank(message = "Arguments must not be empty")
            Map<String, Object> arguments
    ) {}
}
