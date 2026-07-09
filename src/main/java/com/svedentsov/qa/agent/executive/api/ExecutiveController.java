package com.svedentsov.qa.agent.executive.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.executive.api.dto.ExecutiveDashboardRequest;
import com.svedentsov.qa.agent.executive.api.dto.PortfolioStrategyRequest;
import com.svedentsov.qa.agent.executive.model.ExecutiveDashboard;
import com.svedentsov.qa.optimization.ExecutiveDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/executive")
@RequiredArgsConstructor
@Tag(name = "Executive Agents", description = "API для получения стратегических инсайтов по всему портфелю")
public class ExecutiveController {

    private final AgentPipelineExecutionService orchestratorService;
    private final ExecutiveDashboardService dashboardService;

    @PostMapping("/portfolio-strategy")
    @Operation(summary = "Сформировать стратегический план по портфелю проектов (AI CTO)",
            description = "Запускает конвейер 'executive-governor-pipeline' для анализа технического здоровья и рисков всех проектов.")
    public Mono<List<AgentResult>> generatePortfolioStrategy(@Valid @RequestBody PortfolioStrategyRequest request) {
        return orchestratorService.runPipeline("executive-governor-pipeline", request.toAgentContext());
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Получить сводный дашборд для руководства (Executive Command Center)",
            description = "Асинхронно запускает всех AI-губернаторов и агрегирует их отчеты в единую панель управления.")
    public Mono<ExecutiveDashboard> getExecutiveDashboard(@Valid ExecutiveDashboardRequest request) {
        return dashboardService.generateDashboard(request.toAgentContext());
    }
}
