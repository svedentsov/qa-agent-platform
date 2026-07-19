package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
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

    private final AgentPipelineExecutionService orchestratorService;
    private final IndexOptimizerService indexOptimizerService;
    private final PermissionDecisionService permissionDecisionService;

    @PostMapping("/rag/suggest-improvements")
    @Operation(summary = "Проанализировать производительность RAG и предложить улучшения")
    public Mono<List<AgentResult>> suggestRagImprovements() {
        return orchestratorService.runPipeline("rag-optimizer-pipeline", new AgentContext(Map.of()));
    }

    @PostMapping("/index/run")
    @Operation(summary = "Принудительно запустить оптимизацию индекса (Maintenance)")
    public Mono<ResponseEntity<Void>> runIndexOptimization() {
        return permissionDecisionService.requireAdminControlPlane(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
                .then(Mono.defer(indexOptimizerService::runOptimizationAsync))
                .thenReturn(ResponseEntity.noContent().build());
    }
}
