package com.svedentsov.rag.agent.strategy.api;

import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.incidentresponse.api.dto.IncidentAlertRequest;
import com.svedentsov.rag.agent.strategy.api.dto.MarketAnalysisRequest;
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
@RequestMapping("/api/v1/strategy")
@RequiredArgsConstructor
@Tag(name = "Strategic Meta-Agents")
public class ProactiveMetaAgentController {

    private final AgentOrchestratorService orchestratorService;

    @PostMapping("/incident-analysis")
    @Operation(summary = "Принять алерт от системы мониторинга и запустить расследование")
    public Mono<List<AgentResult>> handleMonitoringAlert(@Valid @RequestBody IncidentAlertRequest request) {
        return orchestratorService.invoke("incident-response-pipeline", request.toAgentContext());
    }

    @PostMapping("/analyze-market-opportunity")
    @Operation(summary = "Проанализировать конкурента и найти пробелы в функциональности")
    public Mono<List<AgentResult>> analyzeMarketOpportunity(@Valid @RequestBody MarketAnalysisRequest request) {
        return orchestratorService.invoke("market-opportunity-pipeline", request.toAgentContext());
    }
}
