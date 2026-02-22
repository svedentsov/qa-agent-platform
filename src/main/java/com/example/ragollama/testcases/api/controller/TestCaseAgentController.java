package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator.AgentInfo;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator.ExecutionMode;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator.WorkflowType;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator.WorkflowResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API для запуска и управления AI-агентами тест-кейсов.
 */
@RestController
@RequestMapping("/api/v1/testcases/agents")
@RequiredArgsConstructor
@Tag(name = "TestCase Agents", description = "API для управления AI-агентами тест-кейсов")
public class TestCaseAgentController {

    private final TestCaseAgentOrchestrator orchestrator;

    // ==================== Agent Info ====================

    @GetMapping
    @Operation(summary = "Получить список доступных агентов")
    public Mono<ResponseEntity<List<AgentInfo>>> getAvailableAgents() {
        return Mono.just(ResponseEntity.ok(orchestrator.getAvailableAgents()));
    }

    @GetMapping("/for-status/{status}")
    @Operation(summary = "Получить агентов, доступных для статуса тест-кейса")
    public Mono<ResponseEntity<List<AgentInfo>>> getAgentsForStatus(
            @PathVariable String status) {
        return Mono.just(ResponseEntity.ok(orchestrator.getAgentsForStatus(status)));
    }

    // ==================== Single Agent Execution ====================

    @PostMapping("/{agentName}/execute")
    @Operation(summary = "Запустить отдельного агента")
    public Mono<ResponseEntity<AgentResult>> executeAgent(
            @PathVariable String agentName,
            @RequestBody AgentExecutionRequest request) {
        
        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.getTestCaseId())
                .input("projectId", request.getProjectId())
                .inputs(request.getInput() != null ? request.getInput() : Map.of())
                .build();

        return orchestrator.runAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Workflow Execution ====================

    @PostMapping("/workflow")
    @Operation(summary = "Запустить workflow агентов")
    public Mono<ResponseEntity<WorkflowResult>> executeWorkflow(
            @RequestBody WorkflowExecutionRequest request) {
        
        WorkflowType workflowType = WorkflowType.valueOf(request.getWorkflowType());
        ExecutionMode mode = request.getMode() != null 
                ? ExecutionMode.valueOf(request.getMode()) 
                : ExecutionMode.SEMI_AUTO;

        return orchestrator.runWorkflow(
                workflowType,
                request.getTestCaseId(),
                request.getProjectId(),
                mode,
                request.getInput() != null ? request.getInput() : Map.of()
        ).map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/full-review")
    @Operation(summary = "Запустить полный анализ тест-кейса")
    public Mono<ResponseEntity<WorkflowResult>> executeFullReview(
            @RequestBody WorkflowExecutionRequest request) {
        
        return orchestrator.runWorkflow(
                WorkflowType.FULL_REVIEW,
                request.getTestCaseId(),
                request.getProjectId(),
                request.getMode() != null ? ExecutionMode.valueOf(request.getMode()) : ExecutionMode.SEMI_AUTO,
                request.getInput() != null ? request.getInput() : Map.of()
        ).map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/quick-check")
    @Operation(summary = "Запустить быструю проверку тест-кейса")
    public Mono<ResponseEntity<WorkflowResult>> executeQuickCheck(
            @RequestBody WorkflowExecutionRequest request) {
        
        return orchestrator.runWorkflow(
                WorkflowType.QUICK_CHECK,
                request.getTestCaseId(),
                request.getProjectId(),
                request.getMode() != null ? ExecutionMode.valueOf(request.getMode()) : ExecutionMode.SEMI_AUTO,
                request.getInput() != null ? request.getInput() : Map.of()
        ).map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/duplicate-scan")
    @Operation(summary = "Запустить поиск дубликатов")
    public Mono<ResponseEntity<WorkflowResult>> executeDuplicateScan(
            @RequestBody WorkflowExecutionRequest request) {
        
        return orchestrator.runWorkflow(
                WorkflowType.DUPLICATE_SCAN,
                request.getTestCaseId(),
                request.getProjectId(),
                request.getMode() != null ? ExecutionMode.valueOf(request.getMode()) : ExecutionMode.SEMI_AUTO,
                request.getInput() != null ? request.getInput() : Map.of()
        ).map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/priority-analysis")
    @Operation(summary = "Запустить анализ приоритета")
    public Mono<ResponseEntity<WorkflowResult>> executePriorityAnalysis(
            @RequestBody WorkflowExecutionRequest request) {
        
        return orchestrator.runWorkflow(
                WorkflowType.PRIORITY_ANALYSIS,
                request.getTestCaseId(),
                request.getProjectId(),
                request.getMode() != null ? ExecutionMode.valueOf(request.getMode()) : ExecutionMode.SEMI_AUTO,
                request.getInput() != null ? request.getInput() : Map.of()
        ).map(ResponseEntity::ok);
    }

    // ==================== Parallel Execution ====================

    @PostMapping("/parallel")
    @Operation(summary = "Запустить несколько агентов параллельно")
    public Mono<ResponseEntity<Map<String, AgentResult>>> executeAgentsParallel(
            @RequestBody ParallelExecutionRequest request) {
        
        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.getTestCaseId())
                .input("projectId", request.getProjectId())
                .inputs(request.getInput() != null ? request.getInput() : Map.of())
                .build();

        return orchestrator.runAgentsParallel(request.getAgentNames(), context)
                .map(ResponseEntity::ok);
    }

    // ==================== DTOs ====================

    @lombok.Data
    public static class AgentExecutionRequest {
        private UUID testCaseId;
        private UUID projectId;
        private Map<String, Object> input;
    }

    @lombok.Data
    public static class WorkflowExecutionRequest {
        private String workflowType;
        private UUID testCaseId;
        private UUID projectId;
        private String mode;
        private Map<String, Object> input;
    }

    @lombok.Data
    public static class ParallelExecutionRequest {
        private List<String> agentNames;
        private UUID testCaseId;
        private UUID projectId;
        private Map<String, Object> input;
    }
}