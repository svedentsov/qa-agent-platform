package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.tms.application.dto.AgentExecutionResult;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.AgentExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * REST контроллер для AI-агентов, работающих с тест-кейсами.
 * 
 * Рефакторинг: наследует AbstractAgentController для унификации запуска агентов.
 * Использует AgentContextBuilder для создания контекста.
 * 
 * @see AbstractAgentController
 * @see AgentContextBuilder
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@Tag(name = "Test Case Agents", description = "API для AI-агентов тест-кейсов")
public class TestCaseAgentController extends AbstractAgentController {

    private final AgentExecutionHistoryService historyService;

    public TestCaseAgentController(
            AgentExecutionService agentExecutionService,
            AgentContextBuilder contextBuilder,
            AgentExecutionHistoryService historyService) {
        super(agentExecutionService, contextBuilder);
        this.historyService = historyService;
    }

    @PostMapping("/test-cases/{id}/agents/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-reviewer", context);
    }

    @PostMapping("/test-cases/{id}/agents/similar")
    @Operation(summary = "Найти похожие тест-кейсы")
    public Mono<ResponseEntity<AgentResult>> findSimilarCases(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0.7") double minSimilarity,
            @RequestParam(defaultValue = "10") int maxResults,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(id)
                        .input("minSimilarity", minSimilarity)
                        .input("maxResults", maxResults));
        
        return executeWithContext("test-case-similarity", context);
    }

    @PostMapping("/test-cases/{id}/agents/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-prioritizer", context);
    }

    @PostMapping("/test-cases/{id}/agents/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-smart-tagger", context);
    }

    @PostMapping("/test-cases/{id}/agents/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.forDependencyAnalysis(id, relatedTestCaseIds);
        return executeWithContext("test-case-dependency-analyzer", context);
    }

    @PostMapping("/projects/{projectId}/agents/duplicates")
    @Operation(summary = "Поиск дубликатов в проекте")
    public Mono<ResponseEntity<AgentResult>> findDuplicates(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0.85") double threshold,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        AgentContext context = contextBuilder.forDeduplication(projectId, threshold);
        return executeWithContext("test-case-deduplicator", context);
    }

    @GetMapping("/test-cases/{id}/agents/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }
}