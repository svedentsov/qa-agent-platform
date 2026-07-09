package com.svedentsov.qa.agent.openapi.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.openapi.api.dto.SpecDriftAnalysisRequest;
import com.svedentsov.qa.agent.openapi.api.dto.SpecToTestRequest;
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
@RequestMapping("/api/v1/agents/openapi")
@RequiredArgsConstructor
@Tag(name = "OpenAPI Agents", description = "API для семантического анализа OpenAPI спецификаций")
public class OpenApiAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/analyze-drift")
    @Operation(summary = "Обнаружить расхождения (drift) между спецификацией и кодом",
            description = "Запускает 'spec-drift-sentinel-pipeline', который сравнивает эндпоинты из " +
                    "спецификации с реально существующими в приложении.")
    public Mono<List<AgentResult>> analyzeSpecDrift(@Valid @RequestBody SpecDriftAnalysisRequest request) {
        return orchestratorService.runPipeline("spec-drift-sentinel-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-test")
    @Operation(summary = "Сгенерировать код API-теста из спецификации")
    public Mono<List<AgentResult>> generateTestFromSpec(@Valid @RequestBody SpecToTestRequest request) {
        return orchestratorService.runPipeline("spec-to-test-generation-pipeline", request.toAgentContext());
    }
}
