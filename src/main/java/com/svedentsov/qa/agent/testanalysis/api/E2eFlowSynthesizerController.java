package com.svedentsov.qa.agent.testanalysis.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.testanalysis.api.dto.E2eFlowSynthesizerRequest;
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
@RequestMapping("/api/v1/agents/e2e")
@RequiredArgsConstructor
@Tag(name = "E2E Flow Synthesizer Agent", description = "API для синтеза сквозных тестов")
public class E2eFlowSynthesizerController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/synthesize")
    @Operation(summary = "Синтезировать E2E-тест из описания пользовательского сценария")
    public Mono<List<AgentResult>> synthesizeE2eFlow(@Valid @RequestBody E2eFlowSynthesizerRequest request) {
        return orchestratorService.runPipeline("e2e-flow-synthesis-pipeline", request.toAgentContext());
    }
}
