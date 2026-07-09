package com.svedentsov.qa.agent.mlops.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.mlops.api.dto.DriftDetectionRequest;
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
@RequestMapping("/api/v1/agents/mlops")
@RequiredArgsConstructor
@Tag(name = "MLOps Agents", description = "API для мониторинга ML-моделей")
public class MLOpsAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/detect-feature-drift")
    @Operation(summary = "Обнаружить дрейф признаков (Feature Drift) между двумя наборами данных")
    public Mono<List<AgentResult>> detectFeatureDrift(@Valid @RequestBody DriftDetectionRequest request) {
        return orchestratorService.runPipeline("ml-feature-drift-pipeline", request.toAgentContext());
    }
}
