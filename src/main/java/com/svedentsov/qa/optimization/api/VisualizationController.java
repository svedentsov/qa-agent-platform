package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.VisualizationRequest;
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
@RequestMapping("/api/v1/visualizations")
@RequiredArgsConstructor
@Tag(name = "Visualization Agent", description = "API для генерации графиков и диаграмм из данных")
public class VisualizationController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/generate")
    @Operation(summary = "Сгенерировать код визуализации из данных")
    public Mono<List<AgentResult>> generateVisualization(@Valid @RequestBody VisualizationRequest request) {
        return orchestratorService.runPipeline("visualization-pipeline", request.toAgentContext());
    }
}
