package com.example.ragollama.optimization.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.optimization.api.dto.ResourceAllocationRequest;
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
@RequestMapping("/api/v1/resource-allocation")
@RequiredArgsConstructor
@Tag(name = "Resource Allocation Agent", description = "API для анализа и оптимизации инфраструктурных ресурсов")
public class ResourceAllocationController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/analyze")
    @Operation(summary = "Проанализировать использование ресурсов и предложить оптимизацию")
    public Mono<List<AgentResult>> analyzeAndSuggest(@Valid @RequestBody ResourceAllocationRequest request) {
        return orchestratorService.invoke("resource-allocation-pipeline", request.toAgentContext());
    }
}
