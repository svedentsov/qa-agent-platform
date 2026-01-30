package com.example.ragollama.agent.architecture.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.architecture.api.dto.ArchConsistencyRequest;
import com.example.ragollama.agent.architecture.api.dto.ArchitecturalGuidanceRequest;
import com.example.ragollama.agent.architecture.api.dto.VisualizationRequest;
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
@RequestMapping("/api/v1/agents/architecture")
@RequiredArgsConstructor
@Tag(name = "Architecture Agents", description = "API для проверки архитектурной консистентности и получения ревью")
public class ArchitectureAgentController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/check-consistency")
    @Operation(summary = "Проверить измененный код на соответствие эталонной архитектуре")
    public Mono<List<AgentResult>> checkArchitectureConsistency(@Valid @RequestBody ArchConsistencyRequest request) {
        return orchestratorService.invoke("arch-consistency-mapping-pipeline", request.toAgentContext());
    }

    @PostMapping("/full-review")
    @Operation(summary = "Получить полное архитектурное ревью для изменений (AI Governor)")
    public Mono<List<AgentResult>> getFullArchitecturalReview(@Valid @RequestBody ArchitecturalGuidanceRequest request) {
        return orchestratorService.invoke("architectural-guardian-pipeline", request.toAgentContext());
    }

    @PostMapping("/visualize")
    @Operation(summary = "Сгенерировать диаграмму зависимостей для изменений")
    public Mono<List<AgentResult>> visualizeDependencies(@Valid @RequestBody VisualizationRequest request) {
        return orchestratorService.invoke("architecture-visualization-pipeline", request.toAgentContext());
    }
}
