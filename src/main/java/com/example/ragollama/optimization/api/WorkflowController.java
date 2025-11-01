package com.example.ragollama.optimization.api;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.optimization.WorkflowExecutionService;
import com.example.ragollama.optimization.api.dto.WorkflowRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Контроллер для AI-агента, оркестрирующего сложные, нелинейные рабочие процессы.
 */
@RestController
@RequestMapping("/api/v1/workflows")
@RequiredArgsConstructor
@Tag(name = "Workflow Orchestrator", description = "API для выполнения сложных, нелинейных рабочих процессов (DAGs)")
public class WorkflowController {

    private final SelfCorrectingPlannerService plannerService;
    private final WorkflowExecutionService executionService;

    /**
     * Принимает высокоуровневую цель, строит граф выполнения (DAG) и асинхронно выполняет его.
     *
     * @param request DTO с описанием цели и начальным контекстом.
     * @return {@link Mono} с финальным списком результатов всех выполненных агентов.
     */
    @PostMapping("/execute")
    @Operation(summary = "Выполнить сложный рабочий процесс (workflow) по его описанию")
    public Mono<List<AgentResult>> executeWorkflow(@Valid @RequestBody WorkflowRequest request) {
        return plannerService.createWorkflow(request.goal(), request.toAgentContext().payload())
                .flatMap(workflow -> executionService.executeWorkflow(workflow, request.toAgentContext(), UUID.randomUUID()));
    }
}
