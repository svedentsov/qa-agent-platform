package com.svedentsov.qa.cognitive.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.cognitive.api.dto.AnalogyRequest;
import com.svedentsov.qa.cognitive.api.dto.SimulationRequest;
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
@RequestMapping("/api/v1/cognitive-engine")
@RequiredArgsConstructor
@Tag(name = "Cognitive Engine API", description = "API для доступа к продвинутым когнитивным функциям (Аналогии, Синтез, Симуляция)")
public class CognitiveEngineController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/find-analogy")
    @Operation(summary = "Найти творческое решение проблемы по аналогии")
    public Mono<List<AgentResult>> findAnalogy(@Valid @RequestBody AnalogyRequest request) {
        return orchestratorService.runPipeline("analogy-engine-pipeline", request.toAgentContext());
    }

    @PostMapping("/simulate")
    @Operation(summary = "Запустить симуляцию 'Что если?' для гипотетической цели")
    public Mono<List<AgentResult>> runSimulation(@Valid @RequestBody SimulationRequest request) {
        return orchestratorService.runPipeline("qualia-simulation-pipeline", request.toAgentContext());
    }
}
