package com.svedentsov.qa.agent.ux.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ux.api.dto.UserSimulationRequest;
import com.svedentsov.qa.agent.ux.api.dto.UxHeuristicsRequest;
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
@RequestMapping("/api/v1/agents/ux")
@RequiredArgsConstructor
@Tag(name = "UX/UI Agents", description = "API для анализа пользовательского интерфейса")
public class UxAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/evaluate-heuristics")
    @Operation(summary = "Оценить HTML на соответствие эвристикам юзабилити")
    public Mono<List<AgentResult>> evaluateUxHeuristics(@Valid @RequestBody UxHeuristicsRequest request) {
        return orchestratorService.runPipeline("ux-heuristics-evaluation-pipeline", request.toAgentContext());
    }

    @PostMapping("/simulate-user-behavior")
    @Operation(summary = "Запустить AI-агента для симуляции E2E-сценария")
    public Mono<List<AgentResult>> simulateUserBehavior(@Valid @RequestBody UserSimulationRequest request) {
        return orchestratorService.runPipeline("user-behavior-simulation-pipeline", request.toAgentContext());
    }
}
