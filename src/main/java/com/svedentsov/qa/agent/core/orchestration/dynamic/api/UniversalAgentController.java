package com.svedentsov.qa.agent.core.orchestration.dynamic.api;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.core.orchestration.dynamic.api.dto.DynamicTaskRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeWorkflowInvoker;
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

@RestController
@RequestMapping("/api/v1/agents")
@RequiredArgsConstructor
@Tag(name = "Динамический оркестратор агентов", description = "API для выполнения сложных задач с помощью динамических конвейеров")
public class UniversalAgentController {

    private final AgentRuntimeWorkflowInvoker runtimeWorkflowInvoker;

    @PostMapping("/execute-task")
    @Operation(summary = "Выполнить сложную задачу с помощью ИИ-планировщика",
            description = "Принимает задачу на естественном языке. Планировщик языковой модели создает план из доступных " +
                    "агентов-инструментов, который затем выполняется.")
    public Mono<List<AgentResult>> executeDynamicTask(@Valid @RequestBody DynamicTaskRequest request) {
        return runtimeWorkflowInvoker.invoke(request.taskDescription(), request.toAgentContext());
    }
}
