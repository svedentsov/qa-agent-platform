package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.AssistantWorkflowBridge;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowPort;
import com.svedentsov.qa.optimization.api.dto.WorkflowRequest;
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

@RestController("workflowOrchestratorController")
@RequestMapping("/api/v1/workflows")
@RequiredArgsConstructor
@Tag(name = "Workflow Orchestrator", description = "API для выполнения сложных, нелинейных рабочих процессов (DAGs)")
public class WorkflowController {

    private final AssistantWorkflowPort workflowPort;

    @PostMapping("/execute")
    @Operation(summary = "Выполнить сложный рабочий процесс (workflow) по его описанию")
    public Mono<List<AgentResult>> executeWorkflow(@Valid @RequestBody WorkflowRequest request) {
        return AssistantWorkflowBridge.invoke(workflowPort, request.goal(), request.toAgentContext());
    }
}
