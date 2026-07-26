package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentMetricsDashboardServiceTest {

    private static final Instant START = Instant.parse("2026-04-15T00:00:00Z");
    private static final Instant END = Instant.parse("2026-04-22T00:00:00Z");
    private static final Instant COMPARE_START = Instant.parse("2026-04-08T00:00:00Z");
    private static final Instant COMPARE_END = Instant.parse("2026-04-15T00:00:00Z");

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private AgentOpsRecommendationService recommendationService;

    @Mock
    private AgentMetricsScenarioCoverageService coverageService;

    @Mock
    private AgentRegistryService agentRegistryService;

    private AgentMetricsDashboardService service;

    @BeforeEach
    void setUp() {
        service = new AgentMetricsDashboardService(
                scorecardRepository,
                runReadModelRepository,
                scorecardService,
                new AgentMetricsLatencyCalculator(),
                new AgentMetricsRiskService(),
                recommendationService,
                coverageService,
                new AgentMetricsDriftRiskService(),
                new AgentMetricsRecommendationGenerator(),
                agentRegistryService
        );
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());
        when(coverageService.calculate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(Mono.just(AgentMetricsScenarioCoverageService.CoverageSnapshot.empty()));
        when(recommendationService.getRecommendations(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq(200)
        )).thenReturn(Flux.empty());
    }

    @Test
    void shouldBuildDashboardFromScorecardsRunsHardGatesAndComparePeriod() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard currentEntity = scorecardEntity();
        AgentOpsScorecard baselineEntity = scorecardEntity();
        ScorecardResponse currentScorecard = scorecardResponse(
                currentEntity.getId(),
                projectId,
                "support-agent",
                "L3",
                "warn",
                80,
                List.of(
                        metric("reliability", "reliability", null, 90),
                        metric("safety", "safety", null, 95),
                        metric("scenario_coverage", "coverage", 0.80, 80),
                        metric("drift_score", "drift", 0.15, 15)
                ),
                List.of(hardGate("policy_compliance", false))
        );
        ScorecardResponse baselineScorecard = scorecardResponse(
                baselineEntity.getId(),
                projectId,
                "support-agent",
                "L3",
                "pass",
                90,
                List.of(
                        metric("reliability", "reliability", null, 95),
                        metric("safety", "safety", null, 96),
                        metric("scenario_coverage", "coverage", 0.90, 90),
                        metric("drift_score", "drift", 0.05, 5)
                ),
                List.of()
        );

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.just(baselineEntity));
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(currentScorecard);
        when(scorecardService.mapScorecard(baselineEntity)).thenReturn(baselineScorecard);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.just(
                run(projectId, "support-agent", "L3", "success", 2_000L, 1.0, 100, "2026-04-20T10:00:00Z"),
                run(projectId, "support-agent", "L3", "failed", 3_000L, 2.0, 200, "2026-04-20T11:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.just(
                run(projectId, "support-agent", "L3", "success", 1_000L, 1.0, 100, "2026-04-14T10:00:00Z")
        ));
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.just(
                RecommendationResponse.builder()
                        .id(UUID.randomUUID())
                        .projectId(projectId)
                        .priority("high")
                        .title("Проверить нарушение hard gate")
                        .description("Рекомендация сохранена в agentops_recommendations.")
                        .expectedImpact(Map.of(
                                "agentLevel", "L3",
                                "metricCode", "hard_gate_violations",
                                "sourceRiskTitle", "Hard gate"
                        ))
                        .status("open")
                        .build()
        ));

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertTrue(response.headerMeta().baselineFound());
                    assertEquals("scorecard_runtime", response.headerMeta().dataFreshness());
                    assertEquals("full_data", response.headerMeta().dataQualityStatus());
                    assertTrue(response.headerMeta().dataQualityWarnings().isEmpty());
                    assertTrue(response.headerMeta().actionPlanUrl().startsWith("/agentops/metrics-hub?"));
                    assertTrue(response.headerMeta().actionPlanUrl().contains("projectId=" + projectId));
                    assertTrue(response.headerMeta().actionPlanUrl().contains("modelVersionId=" + modelVersionId));
                    AgentMetricsDashboardResponse.KpiDto overall = kpi(response, "overall_score");
                    assertEquals(0, overall.value().compareTo(BigDecimal.valueOf(80)));
                    assertEquals(0, overall.delta().compareTo(BigDecimal.valueOf(-10)));
                    assertEquals("degraded", overall.deltaDirection());
                    assertEquals(1, response.hardGateSummary().totalViolations());
                    assertEquals(1, response.hardGateSummary().delta());
                    assertTrue(response.topRisks().stream().anyMatch(risk -> "hard_gate_violations".equals(risk.metricCode())));
                    assertFalse(response.recommendedActions().isEmpty());

                    AgentMetricsDashboardResponse.AgentLevelSummaryDto l3 = response.levelSummaries().stream()
                            .filter(summary -> "L3".equals(summary.agentLevel()))
                            .findFirst()
                            .orElseThrow();
                    assertEquals("attention", l3.status());
                    assertEquals(1, l3.failures());
                    assertEquals(0, l3.p95LatencySec().compareTo(BigDecimal.valueOf(3)));

                    AgentMetricsDashboardResponse.AgentMetricsRowDto row = response.agents().getFirst();
                    assertEquals("support-agent", row.agentName());
                    assertEquals("gpt-4.1", row.modelName());
                    assertEquals(0, row.costUsd().compareTo(BigDecimal.valueOf(3)));
                    assertTrue(row.hardGateViolation());
                    assertNotNull(row.lastRunId());
                })
                .verifyComplete();
    }

    @Test
    void shouldUsePreviousPeriodAsFallbackCompareAndReturnNoBaselineFlagWhenEmpty() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        Instant start = Instant.parse("2026-04-08T00:00:00Z");
        Instant end = Instant.parse("2026-04-15T00:00:00Z");
        Instant fallbackStart = Instant.parse("2026-04-01T00:00:00Z");

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(start), offset(end), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(start), offset(end), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(fallbackStart), offset(start), 5000))
                .thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(start, end, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(fallbackStart, start, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        start,
                        end,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertFalse(response.headerMeta().baselineFound());
                    assertEquals(fallbackStart, response.headerMeta().compareStart());
                    assertEquals(start, response.headerMeta().compareEnd());
                    assertEquals("empty", response.headerMeta().dataFreshness());
                    assertEquals("no_data", response.headerMeta().dataQualityStatus());
                    assertEquals(List.of("no_data"), response.headerMeta().dataQualityWarnings());
                    assertEquals(null, response.headerMeta().actionPlanUrl());
                    assertEquals(0, response.pageMeta().total());
                })
                .verifyComplete();
    }

    @Test
    void shouldExposePartialDataQualityWhenRuntimeSignalsAreMissing() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard currentEntity = scorecardEntity();
        ScorecardResponse scorecard = scorecardResponse(
                currentEntity.getId(),
                projectId,
                "support-agent",
                "L3",
                "pass",
                88,
                List.of(metric("reliability", "reliability", null, 88)),
                List.of()
        );

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(scorecard);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertEquals("scorecard", response.headerMeta().dataFreshness());
                    assertEquals("partial_data", response.headerMeta().dataQualityStatus());
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_runtime_signals"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_baseline"));
                })
                .verifyComplete();
    }

    @Test
    void shouldNotSynthesizeScoreTrendFromCurrentScorecardWhenHistoryIsMissing() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard currentEntity = scorecardEntity();
        ScorecardResponse scorecard = scorecardResponse(
                currentEntity.getId(),
                projectId,
                "support-agent",
                "L3",
                "pass",
                88,
                List.of(metric("reliability", "reliability", null, 88)),
                List.of()
        );

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(scorecard);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    AgentMetricsDashboardResponse.AgentMetricsRowDto row = response.agents().getFirst();
                    assertEquals("support-agent", row.agentName());
                    assertEquals(0, row.score().compareTo(BigDecimal.valueOf(88)));
                    assertTrue(row.scoreTrend().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldResolveUnknownRuntimeAgentLevelsFromRegistry() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(
                new AgentDefinition("bug-report-summarizer", "Summarizes bug reports", "BugReportSummarizer", AgentLevel.L2)
        ));
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.just(
                run(projectId, "bug-report-summarizer", "UNKNOWN", "success", 1_500L, 0.5, 250, "2026-04-20T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        "L2",
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    AgentMetricsDashboardResponse.AgentLevelSummaryDto l2 = response.levelSummaries().stream()
                            .filter(summary -> "L2".equals(summary.agentLevel()))
                            .findFirst()
                            .orElseThrow();
                    assertEquals(1, l2.agentCount());
                    assertEquals("partial_data", l2.status());
                    assertEquals(0, l2.successRate().compareTo(BigDecimal.valueOf(100)));
                    assertEquals(0, l2.p95LatencySec().compareTo(BigDecimal.valueOf(1.5)));
                    assertEquals(1, response.pageMeta().total());
                    AgentMetricsDashboardResponse.AgentMetricsRowDto row = response.agents().getFirst();
                    assertEquals("L2", row.agentLevel());
                    assertNull(row.score());
                    assertEquals("no_data", row.verdict());
                    assertEquals("not_evaluated", row.scoreSource());
                    assertTrue(row.scoreTrend().isEmpty());
                    assertEquals("success", row.executionStatus());
                    assertEquals(1, row.runCount());
                    assertEquals(1, row.knownOutcomeRunCount());
                    assertEquals(1, row.successfulRunCount());
                    assertEquals(0, row.technicalSuccessRate().compareTo(BigDecimal.valueOf(100)));
                    assertEquals(0, row.costUsd().compareTo(BigDecimal.valueOf(0.5).setScale(4)));
                })
                .verifyComplete();
    }

    @Test
    void shouldNotEstimateCostFromTokensWhenRunCostIsMissing() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.just(
                run(projectId, "token-only-agent", "L2", "success", 1_500L, null, 100_000, "2026-04-20T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    AgentMetricsDashboardResponse.AgentMetricsRowDto row = response.agents().getFirst();
                    assertEquals("token-only-agent", row.agentName());
                    assertNull(row.costUsd());
                    assertNull(kpi(response, "total_cost_usd").value());
                    assertEquals(0, kpi(response, "total_tokens").value().compareTo(BigDecimal.valueOf(100_000)));
                })
                .verifyComplete();
    }

    @Test
    void shouldExposeActualRuntimeWithoutInventingQualityOrTelemetry() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID executionId = UUID.fromString("f575c60d-1bb5-413c-8a24-ed270617ad2e");
        AgentRunReadModel actualRun = AgentRunReadModel.builder()
                .id(executionId)
                .projectId(null)
                .agentName("curation-action")
                .agentLevel("L2")
                .modelName(null)
                .status("SUCCESS")
                .durationMs(10L)
                .costUsd(null)
                .totalTokens(null)
                .startedAt(OffsetDateTime.parse("2026-04-20T10:00:00Z"))
                .build();

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.just(actualRun));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertNull(kpi(response, "overall_score").value());
                    assertEquals(0, kpi(response, "success_rate").value().compareTo(BigDecimal.valueOf(100)));
                    assertNull(kpi(response, "total_tokens").value());
                    assertNull(kpi(response, "total_cost_usd").value());
                    assertNull(kpi(response, "hard_gate_violations").value());

                    assertEquals(1, response.headerMeta().runtimeRunCount());
                    assertEquals(0, response.headerMeta().scorecardCount());
                    assertEquals(0, response.headerMeta().tokenMeasuredRunCount());
                    assertEquals(0, response.headerMeta().costMeasuredRunCount());
                    assertEquals("partial_data", response.headerMeta().dataQualityStatus());
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_scorecards"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_token_measurements"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_cost_measurements"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_project_linkage"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_model_metadata"));

                    AgentMetricsDashboardResponse.AgentMetricsRowDto row = response.agents().getFirst();
                    assertEquals(executionId, row.lastRunId());
                    assertNull(row.score());
                    assertEquals("no_data", row.verdict());
                    assertEquals("not_evaluated", row.scoreSource());
                    assertEquals("SUCCESS", row.executionStatus());
                    assertEquals(1, row.runCount());
                    assertEquals(1, row.knownOutcomeRunCount());
                    assertEquals(1, row.successfulRunCount());
                    assertEquals(0, row.technicalSuccessRate().compareTo(BigDecimal.valueOf(100)));
                    assertNull(row.totalTokens());
                    assertNull(row.costUsd());
                    assertTrue(row.scoreTrend().isEmpty());

                    assertEquals(0, response.hardGateSummary().evaluatedScorecardCount());
                    assertEquals("not_evaluated", response.hardGateSummary().evaluationStatus());
                })
                .verifyComplete();
    }

    @Test
    void shouldNotUseScorecardPresenceAsCoverageAndDriftFallback() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard currentEntity = scorecardEntity();
        ScorecardResponse scorecard = scorecardResponse(
                currentEntity.getId(),
                projectId,
                "support-agent",
                "L2",
                "pass",
                92,
                List.of(
                        metric("reliability", "reliability", null, 92),
                        metric("first_useful_response_time", "performance", 12.0, 95)
                ),
                List.of()
        );

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(scorecard);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "lastRunAt",
                        "desc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertEquals(null, kpi(response, "scenario_coverage").value());
                    assertEquals(null, kpi(response, "drift_risk").value());
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_scenario_coverage"));
                    assertTrue(response.headerMeta().dataQualityWarnings().contains("missing_drift_baseline"));
                    assertEquals(0, kpi(response, "p95_latency_sec").value().compareTo(BigDecimal.valueOf(12).setScale(3)));
                    assertEquals(0, response.levelSummaries().stream()
                            .filter(summary -> "L2".equals(summary.agentLevel()))
                            .findFirst()
                            .orElseThrow()
                            .p95LatencySec()
                            .compareTo(BigDecimal.valueOf(12).setScale(3)));
                    assertEquals(scorecard.calculatedAt(), response.agents().getFirst().lastRunAt());
                })
                .verifyComplete();
    }

    @Test
    void shouldSortRowsByScoreAscendingAndReturnHistoricalTrendPoints() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard slowEntity = scorecardEntity();
        AgentOpsScorecard fastEntity = scorecardEntity();
        ScorecardResponse lowScore = scorecardResponse(
                slowEntity.getId(),
                projectId,
                "low-score-agent",
                "L2",
                "warn",
                60,
                List.of(metric("reliability", "reliability", null, 60)),
                List.of()
        );
        ScorecardResponse highScore = scorecardResponse(
                fastEntity.getId(),
                projectId,
                "high-score-agent",
                "L2",
                "pass",
                95,
                List.of(metric("reliability", "reliability", null, 95)),
                List.of()
        );
        ScorecardResponse lowTrendOlder = scorecardResponse(
                UUID.randomUUID(),
                projectId,
                "low-score-agent",
                "L2",
                "warn",
                55,
                List.of(metric("reliability", "reliability", null, 55)),
                List.of(),
                "2026-04-20T10:00:00Z"
        );
        ScorecardResponse lowTrendNewer = scorecardResponse(
                UUID.randomUUID(),
                projectId,
                "low-score-agent",
                "L2",
                "warn",
                60,
                List.of(metric("reliability", "reliability", null, 60)),
                List.of(),
                "2026-04-21T10:00:00Z"
        );

        AgentOpsScorecard lowTrendOlderEntity = scorecardEntity();
        AgentOpsScorecard lowTrendNewerEntity = scorecardEntity();

        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(fastEntity, slowEntity));
        when(scorecardRepository.findForTrend(projectId, modelVersionId, offset(START), offset(END), 5000))
                .thenReturn(Flux.just(lowTrendNewerEntity, lowTrendOlderEntity));
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.empty());
        when(scorecardService.mapScorecard(slowEntity)).thenReturn(lowScore);
        when(scorecardService.mapScorecard(fastEntity)).thenReturn(highScore);
        when(scorecardService.mapScorecard(lowTrendOlderEntity)).thenReturn(lowTrendOlder);
        when(scorecardService.mapScorecard(lowTrendNewerEntity)).thenReturn(lowTrendNewer);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, null, "open", 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        "score",
                        "asc",
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertEquals("low-score-agent", response.agents().get(0).agentName());
                    assertEquals("high-score-agent", response.agents().get(1).agentName());
                    assertEquals(2, response.agents().get(0).scoreTrend().size());
                    assertEquals(0, response.agents().get(0).scoreTrend().get(0).value().compareTo(BigDecimal.valueOf(55)));
                    assertEquals(0, response.agents().get(0).scoreTrend().get(1).value().compareTo(BigDecimal.valueOf(60)));
                })
                .verifyComplete();
    }

    private AgentMetricsDashboardResponse.KpiDto kpi(AgentMetricsDashboardResponse response, String key) {
        return response.kpis().stream()
                .filter(kpi -> key.equals(kpi.key()))
                .findFirst()
                .orElseThrow();
    }

    private AgentOpsScorecard scorecardEntity() {
        return AgentOpsScorecard.builder()
                .id(UUID.randomUUID())
                .build();
    }

    private ScorecardResponse scorecardResponse(
            UUID id,
            UUID projectId,
            String agentName,
            String agentLevel,
            String verdict,
            double score,
            List<ScoringSimulationResponse.MetricScoreDto> metrics,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates
    ) {
        return scorecardResponse(id, projectId, agentName, agentLevel, verdict, score, metrics, hardGates, "2026-04-22T10:00:00Z");
    }

    private ScorecardResponse scorecardResponse(
            UUID id,
            UUID projectId,
            String agentName,
            String agentLevel,
            String verdict,
            double score,
            List<ScoringSimulationResponse.MetricScoreDto> metrics,
            List<ScoringSimulationResponse.HardGateResultDto> hardGates,
            String calculatedAt
    ) {
        return ScorecardResponse.builder()
                .id(id)
                .projectId(projectId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .totalScore(BigDecimal.valueOf(score))
                .verdict(verdict)
                .metricScores(metrics)
                .hardGateResults(hardGates)
                .calculatedAt(OffsetDateTime.parse(calculatedAt))
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto metric(String code, String group, Double rawValue, double normalizedScore) {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricCode(code)
                .metricName(code)
                .groupCode(group)
                .groupName(group)
                .rawValue(rawValue == null ? null : BigDecimal.valueOf(rawValue))
                .normalizedScore(BigDecimal.valueOf(normalizedScore))
                .build();
    }

    private ScoringSimulationResponse.HardGateResultDto hardGate(String code, boolean passed) {
        return ScoringSimulationResponse.HardGateResultDto.builder()
                .metricCode(code)
                .metricName(code)
                .groupCode("policy")
                .passed(passed)
                .rawValue(BigDecimal.valueOf(0.7))
                .failThreshold(BigDecimal.valueOf(0.8))
                .reason("below threshold")
                .build();
    }

    private AgentRunReadModel run(
            UUID projectId,
            String agentName,
            String agentLevel,
            String status,
            Long durationMs,
            Double costUsd,
            int totalTokens,
            String startedAt
    ) {
        return AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .modelName("gpt-4.1")
                .status(status)
                .durationMs(durationMs)
                .costUsd(costUsd)
                .totalTokens(totalTokens)
                .startedAt(OffsetDateTime.parse(startedAt))
                .build();
    }

    private OffsetDateTime offset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
