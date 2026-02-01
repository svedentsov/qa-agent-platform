package com.example.ragollama.agent.executive.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.executive.api.dto.EngineeringVelocityRequest;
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
@RequestMapping("/api/v1/engineering")
@RequiredArgsConstructor
@Tag(name = "Engineering Intelligence Agents", description = "API для анализа и оптимизации SDLC")
public class EngineeringController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/analyze-velocity")
    @Operation(summary = "Проанализировать производительность SDLC (AI VP of Engineering)")
    public Mono<List<AgentResult>> analyzeEngineeringVelocity(@Valid @RequestBody EngineeringVelocityRequest request) {
        return orchestratorService.invoke("engineering-velocity-pipeline", request.toAgentContext());
    }
}
