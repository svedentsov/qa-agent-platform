package com.svedentsov.qa.agent.analytics.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.analytics.api.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/analysis")
@RequiredArgsConstructor
@Tag(name = "Analytics Agents API", description = "API для получения аналитических отчетов от AI-агентов")
public class AnalyticsController {

    private final AgentPipelineExecutionService orchestratorService;
    private final AgentResultMapper agentResultMapper;

    @GetMapping("/test-trends")
    @Operation(summary = "Проанализировать тренды в метриках тестов",
            description = "Анализирует сохраненные результаты за период, вычисляет KPI и генерирует выводы и рекомендации с помощью LLM.")
    public Mono<List<AgentExecutionResponse>> analyzeTestTrends(@Valid TestMetricsAnalysisRequest request) {
        return orchestratorService.runPipeline("test-metrics-analysis-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @GetMapping("/defect-trends")
    @Operation(summary = "Проанализировать и сгруппировать тренды в дефектах")
    public Mono<List<AgentExecutionResponse>> analyzeDefectTrends(@Valid DefectTrendAnalysisRequest request) {
        return orchestratorService.runPipeline("defect-trend-analysis-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/predict-regression")
    @Operation(summary = "Спрогнозировать риск регрессии для изменений в коде")
    public Mono<List<AgentExecutionResponse>> predictRegressionRisk(@Valid @RequestBody RegressionPredictionRequest request) {
        return orchestratorService.runPipeline("regression-prediction-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/customer-impact")
    @Operation(summary = "Проанализировать влияние изменений на пользователей (Customer Impact)")
    public Mono<List<AgentExecutionResponse>> analyzeCustomerImpact(@Valid @RequestBody CustomerImpactAnalysisRequest request) {
        return orchestratorService.runPipeline("customer-impact-analysis-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/release-readiness")
    @Operation(summary = "Получить комплексную оценку готовности релиза")
    public Mono<List<AgentExecutionResponse>> assessReleaseReadiness(@Valid @RequestBody ReleaseReadinessRequest request) {
        return orchestratorService.runPipeline("release-readiness-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/canary")
    @Operation(summary = "Провести канареечный анализ (Kayenta-like)")
    public Mono<List<AgentExecutionResponse>> analyzeCanaryDeployment(@Valid @RequestBody CanaryAnalysisRequest request) {
        return orchestratorService.runPipeline("canary-analysis-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/bug-patterns")
    @Operation(summary = "Проанализировать историю багов и выявить системные паттерны")
    public Mono<List<AgentExecutionResponse>> detectBugPatterns(@Valid @RequestBody BugPatternRequest request) {
        return orchestratorService.runPipeline("bug-pattern-detection-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/test-debt-report")
    @Operation(summary = "Получить отчет о тестовом техническом долге")
    public Mono<List<AgentExecutionResponse>> getTestDebtReport(@Valid @RequestBody TestDebtReportRequest request) {
        return orchestratorService.runPipeline("test-debt-report-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }

    @PostMapping("/canary/orchestrate-decision")
    @Operation(summary = "Провести анализ и оркестровать решение по canary-развертыванию")
    public Mono<List<AgentExecutionResponse>> orchestrateCanaryDecision(@Valid @RequestBody CanaryDecisionRequest request) {
        return orchestratorService.runPipeline("canary-decision-orchestration-pipeline", request.toAgentContext())
                .map(agentResultMapper::toDto);
    }
}
