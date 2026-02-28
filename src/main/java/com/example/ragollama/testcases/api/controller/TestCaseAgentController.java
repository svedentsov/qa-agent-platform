package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.testcases.application.service.AgentExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для AI-агентов, работающих с тест-кейсами.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case Agents", description = "API для AI-агентов тест-кейсов")
public class TestCaseAgentController {

    private final AgentExecutionService agentExecutionService;
    private final AgentExecutionHistoryService historyService;

    @PostMapping("/test-cases/{id}/agents/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                        "test-case-reviewer", Map.of("testCaseId", id), id, null, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/agents/similar")
    @Operation(summary = "Найти похожие тест-кейсы")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> findSimilarCases(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0.7") double minSimilarity,
            @RequestParam(defaultValue = "10") int maxResults,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("testCaseId", id);
        params.put("minSimilarity", minSimilarity);
        params.put("maxResults", maxResults);

        return agentExecutionService.executeAgentForTestCase(
                        "test-case-similarity", params, id, null, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/agents/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> analyzePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                        "test-case-prioritizer", Map.of("testCaseId", id), id, null, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/agents/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                        "test-case-smart-tagger", Map.of("testCaseId", id), id, null, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/agents/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("testCaseId", id);
        params.put("relatedTestCaseIds", relatedTestCaseIds);

        return agentExecutionService.executeAgentForTestCase(
                        "test-case-dependency-analyzer", params, id, null, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/projects/{projectId}/agents/duplicates")
    @Operation(summary = "Поиск дубликатов в проекте")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> findDuplicates(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0.85") double threshold,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("threshold", threshold);

        return agentExecutionService.executeAgentForProject(
                        "test-case-deduplicator", params, projectId, userName)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/test-cases/{id}/agents/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }
}