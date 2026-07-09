package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.TraceAnalysisRequest;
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

@RestController("optimizationObservabilityController")
@RequestMapping("/api/v1/observability")
@RequiredArgsConstructor
@Tag(name = "Observability Director", description = "API для AI-управляемого анализа производительности")
public class ObservabilityController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/analyze-trace")
    @Operation(summary = "Проанализировать распределенный трейс для запроса")
    public Mono<List<AgentResult>> analyzeTrace(@Valid @RequestBody TraceAnalysisRequest request) {
        return orchestratorService.runPipeline("observability-analysis-pipeline", request.toAgentContext());
    }
}
