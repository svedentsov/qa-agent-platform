package com.example.ragollama.tms.agent.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.api.dto.AgentExecutionRequest;
import com.example.ragollama.tms.agent.api.dto.ParallelExecutionRequest;
import com.example.ragollama.tms.agent.api.dto.WorkflowExecutionRequest;
import com.example.ragollama.tms.agent.api.dto.WorkflowResult;
import com.example.ragollama.tms.agent.application.service.AgentContextBuilder;
import com.example.ragollama.tms.agent.application.service.AgentExecutionService;
import com.example.ragollama.tms.agent.domain.model.AgentType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * API для workflow и параллельного выполнения агентов.
 */
@Slf4j
@RestController("tmsWorkflowController")
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "Workflow Execution", description = "API для запуска workflow агентов")
public class WorkflowController extends AbstractAgentController {

    public WorkflowController(AgentExecutionService agentExecutionService, AgentContextBuilder contextBuilder) {
        super(agentExecutionService, contextBuilder);
    }

    // ==================== Generic Agent Execute ====================

    @PostMapping("/{agentName}/execute")
    @Operation(summary = "Запуск агента по имени")
    public Mono<ResponseEntity<AgentResult>> executeAgent(
            @PathVariable String agentName,
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing agent: {} for testCaseId: {}, testCaseIds: {}, projectId: {}, mode: {}", 
                agentName, request.testCaseId(), request.testCaseIds(), request.projectId(), request.mode());

        // Создаём базовый контекст
        Map<String, Object> additionalParams = new HashMap<>();
        if (request.input() != null) {
            additionalParams.putAll(request.input());
        }
        // Добавляем testCaseIds если они есть
        if (request.testCaseIds() != null && !request.testCaseIds().isEmpty()) {
            additionalParams.put("testCaseIds", request.testCaseIds());
        }

        AgentContext context = contextBuilder.forWorkflowExecution(
                request.testCaseId(),
                request.projectId(),
                request.mode(),
                additionalParams.isEmpty() ? null : additionalParams
        );

        return executeWithContext(agentName, context);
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

        AgentContext context = contextBuilder.forWorkflowExecution(
                request.testCaseId(),
                request.projectId(),
                "COMBINED"
        );

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    @PostMapping("/workflow/quick-check")
    @Operation(summary = "Запустить быструю проверку")
    public Mono<ResponseEntity<AgentResult>> executeQuickCheck(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = contextBuilder.forWorkflowExecution(
                request.testCaseId(),
                request.projectId(),
                "SINGLE",
                Map.of("analysisType", "PriorityAnalysisSkill")
        );

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    // ==================== Parallel Execution ====================

    @PostMapping("/parallel")
    @Operation(summary = "Запустить несколько агентов параллельно")
    public Mono<ResponseEntity<Map<String, AgentResult>>> executeAgentsParallel(
            @RequestBody ParallelExecutionRequest request) {

        AgentContext context = contextBuilder.fromMap(Map.of());
        return executeParallel(request.agentNames(), context);
    }
}