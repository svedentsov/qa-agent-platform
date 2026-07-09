package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.PrioritizationRequest;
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
@RequestMapping("/api/v1/prioritization")
@RequiredArgsConstructor
@Tag(name = "Prioritization Agent", description = "API для автоматической приоритизации задач")
public class PrioritizationController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/plan-sprint")
    @Operation(summary = "Сгенерировать приоритизированный план на спринт")
    public Mono<List<AgentResult>> prioritizeBacklog(@Valid @RequestBody PrioritizationRequest request) {
        return orchestratorService.runPipeline("prioritization-pipeline", request.toAgentContext());
    }
}
