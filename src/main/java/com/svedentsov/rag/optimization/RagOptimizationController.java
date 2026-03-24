package com.svedentsov.rag.optimization;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.AgentResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/optimizers")
@RequiredArgsConstructor
@Tag(name = "Optimization Agents", description = "API для запуска анализа и оптимизации RAG-конвейера")
public class RagOptimizationController {

    private final AgentOrchestratorService orchestratorService;
    private final IndexOptimizerService indexOptimizerService;

    @PostMapping("/rag/suggest-improvements")
    @Operation(summary = "Проанализировать производительность RAG и предложить улучшения")
    public Mono<List<AgentResult>> suggestRagImprovements() {
        return orchestratorService.invoke("rag-optimizer-pipeline", new AgentContext(Map.of()));
    }

    @PostMapping("/index/run")
    @Operation(summary = "Принудительно запустить оптимизацию индекса (Maintenance)")
    public Mono<ResponseEntity<Void>> runIndexOptimization() {
        indexOptimizerService.runOptimizationAsync();
        return Mono.just(ResponseEntity.accepted().build());
    }
}
