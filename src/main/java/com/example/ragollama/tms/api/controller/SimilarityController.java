package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsSimilarityAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * API для поиска схожести и дубликатов тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Similarity & Deduplication", description = "API для поиска схожести и дубликатов")
public class SimilarityController {

    private final TmsSimilarityAgent similarityAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Generic Similarity ====================

    @PostMapping("/similarity/execute")
    @Operation(summary = "Анализ схожести тест-кейсов",
            description = "Поиск похожих, дубликатов и кластеризация")
    public Mono<ResponseEntity<AgentResult>> executeSimilarityAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseSimilarity: testCaseId={}, projectId={}, mode={}",
                request.testCaseId(), request.projectId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = buildContext(request);

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Find Similar ====================

    @PostMapping("/similarity/find-similar")
    @Operation(summary = "Поиск похожих тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> findSimilar(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "ID проекта") @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Минимальный порог схожести") @RequestParam(defaultValue = "0.45") double minSimilarity,
            @Parameter(description = "Макс. результатов") @RequestParam(defaultValue = "10") int maxResults) {

        log.info("Finding similar test cases for: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "SimilarityDetectionSkill")
                .input("minSimilarity", minSimilarity)
                .input("maxResults", maxResults)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Find Duplicates ====================

    @PostMapping("/similarity/find-duplicates")
    @Operation(summary = "Поиск дубликатов тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> findDuplicates(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "ID проекта") @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Использовать AI-анализ") @RequestParam(defaultValue = "false") boolean useAi) {

        log.info("Finding duplicates for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "DeduplicationSkill")
                .input("useAiAnalysis", useAi)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Clustering ====================

    @PostMapping("/similarity/cluster")
    @Operation(summary = "Кластеризация тест-кейсов проекта")
    public Mono<ResponseEntity<AgentResult>> clusterTestCases(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @Parameter(description = "Мин. размер кластера") @RequestParam(defaultValue = "3") int minClusterSize,
            @Parameter(description = "Макс. размер кластера") @RequestParam(defaultValue = "15") int maxClusterSize) {

        log.info("Clustering test cases for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "ClusteringSkill")
                .input("minClusterSize", minClusterSize)
                .input("maxClusterSize", maxClusterSize)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Project Deduplication ====================

    @PostMapping("/deduplication/execute")
    @Operation(summary = "Поиск дубликатов тест-кейсов в проекте")
    public Mono<ResponseEntity<AgentResult>> executeDeduplication(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing deduplication for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("mode", "AUTO")
                .input("analysisType", "DeduplicationSkill")
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Specific ====================

    @PostMapping("/test-cases/{id}/similar")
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

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/projects/{projectId}/duplicates")
    @Operation(summary = "Поиск дубликатов в проекте")
    public Mono<ResponseEntity<AgentResult>> findProjectDuplicates(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0.85") double threshold,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forDeduplication(projectId, threshold);
        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Helper Methods ====================

    private AgentContext buildContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }
}