package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.SelfImprovementRequest;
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
@RequestMapping("/api/v1/self-improvement")
@RequiredArgsConstructor
@Tag(name = "Self-Improvement Agent", description = "API для запуска мета-анализа и улучшения AI-агентов")
public class SelfImprovementController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/analyze-and-suggest")
    @Operation(summary = "Проанализировать работу агентов и предложить улучшения промптов")
    public Mono<List<AgentResult>> analyzeAndSuggest(@Valid @RequestBody SelfImprovementRequest request) {
        return orchestratorService.runPipeline("self-improvement-pipeline", request.toAgentContext());
    }
}
