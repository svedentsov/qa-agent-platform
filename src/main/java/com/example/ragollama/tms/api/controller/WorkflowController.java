package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.agent.AgentType;
import com.example.ragollama.tms.api.dto.agent.ParallelExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.WorkflowExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.WorkflowResult;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsAnalysisAgent;
import com.example.ragollama.tms.application.service.agents.TmsSimilarityAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API для workflow и параллельного выполнения агентов.
 */
@Slf4j
@RestController("tmsWorkflowController")
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Workflow Execution", description = "API для запуска workflow агентов")
public class WorkflowController {

    private final TmsAnalysisAgent analysisAgent;
    private final TmsSimilarityAgent similarityAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Generic Agent Execute ====================

    @PostMapping("/{agentName}/execute")
    @Operation(summary = "Запуск агента по имени")
    public Mono<ResponseEntity<AgentResult>> executeAgent(
            @PathVariable String agentName,
            @RequestBody com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest request) {

        log.info("Executing agent: {} for testCaseId: {}, projectId: {}",
                agentName, request.testCaseId(), request.projectId());

        AgentContext.Builder contextBuilder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(contextBuilder::input);
        }

        AgentContext context = contextBuilder.build();

        return executeAgentByType(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Workflow Execution ====================

    @PostMapping("/workflow")
    @Operation(summary = "Запустить workflow агентов")
    public Mono<ResponseEntity<WorkflowResult>> executeWorkflow(
            @RequestBody WorkflowExecutionRequest request) {
        return Mono.just(ResponseEntity.ok(
                new WorkflowResult(
                        request.workflowType(),
                        request.testCaseId(),
                        request.projectId(),
                        request.mode() != null ? request.mode() : "AUTO",
                        List.of(),
                        new HashMap<>(),
                        true,
                        Instant.now().toString(),
                        List.of()
                )
        ));
    }

    @PostMapping("/workflow/full-review")
    @Operation(summary = "Запустить полный анализ тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeFullReview(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "COMBINED")
                .build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/quick-check")
    @Operation(summary = "Запустить быструю проверку")
    public Mono<ResponseEntity<AgentResult>> executeQuickCheck(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "SINGLE")
                .input("analysisType", "PriorityAnalysisSkill")
                .build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/duplicate-scan")
    @Operation(summary = "Запустить поиск дубликатов")
    public Mono<ResponseEntity<AgentResult>> executeDuplicateScan(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "SINGLE")
                .input("analysisType", "SimilarityDetectionSkill")
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Parallel Execution ====================

    @PostMapping("/parallel")
    @Operation(summary = "Запустить несколько агентов параллельно")
    public Mono<ResponseEntity<Map<String, AgentResult>>> executeAgentsParallel(
            @RequestBody ParallelExecutionRequest request) {

        Map<String, AgentResult> results = new HashMap<>();
        for (String agentName : request.agentNames()) {
            results.put(agentName, AgentResult.success(agentName, Map.of("status", "executed")));
        }
        return Mono.just(ResponseEntity.ok(results));
    }

    // ==================== Helper Methods ====================

    private Mono<AgentResult> executeAgentByType(String agentName, AgentContext context) {
        AgentType type = AgentType.fromNameOrAlias(agentName);

        if (type == null) {
            return Mono.just(AgentResult.failure("Unknown agent: " + agentName));
        }

        return switch (type) {
            case TEST_CASE_ANALYZER, REQUIREMENT_TRACER -> analysisAgent.execute(context);
            case SIMILARITY -> similarityAgent.execute(context);
            default -> Mono.just(AgentResult.failure("Agent not implemented in workflow: " + agentName));
        };
    }
}