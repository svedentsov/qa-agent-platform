package com.example.ragollama.agent.strategy.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.strategy.api.dto.MetaAgentRequest;
import com.example.ragollama.agent.strategy.api.dto.SprintPlanningRequest;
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
@RequestMapping("/api/v1/agents/strategy")
@RequiredArgsConstructor
@Tag(name = "Strategic Meta-Agents", description = "API для запуска мета-агентов, принимающих стратегические решения")
public class MetaAgentController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/plan-refactoring")
    @Operation(summary = "Сформировать стратегию рефакторинга (AI Tech Lead)")
    public Mono<List<AgentResult>> planRefactoring(@Valid @RequestBody MetaAgentRequest request) {
        return orchestratorService.invoke("strategic-refactoring-pipeline", request.toAgentContext());
    }

    @PostMapping("/plan-sprint")
    @Operation(summary = "Сформировать план на спринт (AI Product Manager)")
    public Mono<List<AgentResult>> planSprint(@Valid @RequestBody SprintPlanningRequest request) {
        return orchestratorService.invoke("sprint-planning-pipeline", request.toAgentContext());
    }
}
