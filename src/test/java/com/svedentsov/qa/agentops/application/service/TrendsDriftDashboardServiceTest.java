package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.TrendsDriftDashboardResponse;
import com.svedentsov.qa.agentops.application.query.TrendsDriftDashboardQuery;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.TrendsDriftAnomalyReadRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrendsDriftDashboardServiceTest {

    private static final Instant START = Instant.parse("2026-04-30T00:00:00Z");
    private static final Instant END = Instant.parse("2026-05-07T00:00:00Z");
    private static final Instant COMPARE_START = Instant.parse("2026-04-23T00:00:00Z");
    private static final Instant COMPARE_END = Instant.parse("2026-04-30T00:00:00Z");

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private AgentMetricsScenarioCoverageService coverageService;

    @Mock
    private AgentOpsRecommendationService recommendationService;

    @Mock
    private TrendsDriftAnomalyReadRepository anomalyReadRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private TrendsDriftDashboardService service;

    @BeforeEach
    void setUp() {
        service = new TrendsDriftDashboardService(
                scorecardRepository,
                metricResultRepository,
                runReadModelRepository,
                scorecardService,
                coverageService,
                new AgentMetricsDriftRiskService(),
                recommendationService,
                anomalyReadRepository,
                metricDefinitionRepository,
                auditService
        );
        lenient().when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        lenient().when(scorecardRepository.findForTrend(any(), any(), any(), any(), eq(10_000))).thenReturn(Flux.empty());
        lenient().when(metricResultRepository.findForTrendsDrift(any(String[].class), any(), any(), any(), any(), any(), eq(10_000)))
                .thenReturn(Flux.empty());
        lenient().when(coverageService.calculate(any(), any(), any(), any()))
                .thenReturn(Mono.just(AgentMetricsScenarioCoverageService.CoverageSnapshot.empty()));
        lenient().when(recommendationService.getRecommendations(any(), any(), any(), eq(100))).thenReturn(Flux.empty());
        lenient().when(anomalyReadRepository.findRelevantAnomalies(any(), any(), any(), any(String[].class), any(), any(), eq(10_000)))
                .thenReturn(Flux.empty());
        lenient().when(auditService.getRecentProjectEvents(any(), any(), any(), eq(100))).thenReturn(Flux.empty());
    }

    @Test
    void shouldUseCatalogMetricsWhenQueryDoesNotSpecifyMetricCodes() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(
                metricDefinition("custom_quality", "Пользовательское качество", "percent", "higher_is_better")
        ));
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.empty());
        when(metricResultRepository.findForTrendsDrift(
                argThat(codes -> codes != null && codes.length == 1 && "custom_quality".equals(codes[0])),
                eq(projectId),
                eq(modelVersionId),
                any(),
                eq(offset(START)),
                eq(offset(END)),
                eq(10_000)
        )).thenReturn(Flux.just(metricResult(
                projectId,
                modelVersionId,
                "support-agent",
                "custom_quality",
                "Пользовательское качество",
                BigDecimal.valueOf(80),
                "2026-05-06T10:30:00Z"
        )));
        when(metricResultRepository.findForTrendsDrift(
                argThat(codes -> codes != null && codes.length == 1 && "custom_quality".equals(codes[0])),
                eq(projectId),
                eq(modelVersionId),
                any(),
                eq(offset(COMPARE_START)),
                eq(offset(COMPARE_END)),
                eq(10_000)
        )).thenReturn(Flux.just(metricResult(
                projectId,
                modelVersionId,
                "support-agent",
                "custom_quality",
                "Пользовательское качество",
                BigDecimal.valueOf(70),
                "2026-04-29T10:30:00Z"
        )));

        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                null,
                null,
                null,
                null,
                null,
                "agent",
                "day",
                null,
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    assertEquals(List.of("custom_quality"), response.filters().availableMetricCodes());
                    assertEquals(List.of("custom_quality"), response.filters().metricCodes());
                    assertEquals("custom_quality", response.kpis().get(0).key());
                    assertEquals("Пользовательское качество", response.kpis().get(0).title());
                    assertTrue(response.kpis().stream().noneMatch(kpi -> "success_rate".equals(kpi.key())));
                })
                .verifyComplete();
    }

    @Test
    void shouldAggregateKpisTrendsHeatmapAndSelectedDrift() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 1_200L, 0.03, 600, "2026-05-06T10:00:00Z"),
                run("support-agent", "L3", "failed", 2_800L, 0.05, 900, "2026-05-06T11:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z"),
                run("support-agent", "L3", "success", 1_000L, 0.02, 520, "2026-04-29T11:00:00Z")
        ));
        when(recommendationService.getRecommendations(projectId, "support", null, 100)).thenReturn(Flux.just(
                recommendation(null, Map.of("source", "source_health"), "Восстановить источник сигналов"),
                recommendation(null, Map.of("metricCode", "success_rate"), "Разобрать падение успешности")
        ));

        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                "support",
                "L3",
                List.of("success_rate", "p95_latency_sec", "total_tokens"),
                null,
                null,
                "agent",
                "day",
                "success_rate",
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    TrendsDriftDashboardResponse.KpiDto successRate = kpi(response, "success_rate");
                    assertEquals(0, successRate.value().compareTo(BigDecimal.valueOf(50)));
                    assertEquals("degraded", successRate.deltaDirection());
                    assertEquals("critical", successRate.severity());
                    assertNotNull(successRate.currentSampleCount());
                    assertNotNull(successRate.baselineSampleCount());
                    assertNotNull(successRate.severityReason());
                    assertNotNull(successRate.periodLabel());
                    assertFalse(response.metricTrends().isEmpty());
                    TrendsDriftDashboardResponse.DriftHeatmapCellDto selectedCell = response.driftHeatmap().rows().get(0).cells().get(0);
                    assertEquals("success_rate", selectedCell.metricCode());
                    assertEquals("critical", selectedCell.severity());
                    assertNotNull(selectedCell.thresholdContext());
                    assertNotNull(selectedCell.tooltip());
                    assertFalse(response.regressions().isEmpty());
                    assertNotNull(response.selectedDrift());
                    assertEquals("success_rate", response.selectedDrift().metricCode());
                    assertFalse(response.selectedDrift().relatedLinks().isEmpty());
                    assertEquals(1, response.selectedDrift().recommendedActions().size());
                    assertEquals("Разобрать падение успешности", response.selectedDrift().recommendedActions().get(0).title());
                    assertNull(response.selectedDrift().alertStatus());
                    assertEquals(3, response.selectedDrift().verdictDistribution().size());
                    assertEquals("full_data", response.dataQuality().status());
                    assertTrue(response.pageMeta().total() >= 1);
                })
                .verifyComplete();
    }

    @Test
    void shouldUseDerivedBaselineDriftWhenExplicitMetricIsMissing() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsScorecard currentEntity = scorecardEntity();
        AgentOpsScorecard baselineEntity = scorecardEntity();
        when(scorecardRepository.findForTrend(eq(projectId), eq(modelVersionId), eq(offset(START)), eq(offset(END)), eq(10_000)))
                .thenReturn(Flux.just(currentEntity));
        when(scorecardRepository.findForTrend(eq(projectId), eq(modelVersionId), eq(offset(COMPARE_START)), eq(offset(COMPARE_END)), eq(10_000)))
                .thenReturn(Flux.just(baselineEntity));
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(scorecard(
                projectId,
                modelVersionId,
                "support-agent",
                "L3",
                BigDecimal.valueOf(70),
                "warn",
                "2026-05-06T10:00:00Z",
                List.of()
        ));
        when(scorecardService.mapScorecard(baselineEntity)).thenReturn(scorecard(
                projectId,
                modelVersionId,
                "support-agent",
                "L3",
                BigDecimal.valueOf(95),
                "pass",
                "2026-04-29T10:00:00Z",
                List.of()
        ));
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.empty());

        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                null,
                null,
                List.of("baseline_drift"),
                null,
                null,
                "agent",
                "day",
                "drift_score",
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    TrendsDriftDashboardResponse.KpiDto drift = kpi(response, "baseline_drift");
                    assertEquals("derived_drift", drift.sourceType());
                    assertEquals(0, BigDecimal.valueOf(25).compareTo(drift.value()));
                    assertNotNull(response.selectedDrift());
                    assertEquals("baseline_drift", response.selectedDrift().metricCode());
                    assertEquals("drift", response.driftHeatmap().metricGroups().get(0).groupCode());
                    assertEquals(START, response.headerMeta().periodStart());
                    assertNotNull(response.headerMeta().currentBucketStart());
                    assertTrue(response.driftHeatmap().rows().get(0).cells().get(0).sourceType().contains("derived_drift"));
                })
                .verifyComplete();
    }

    @Test
    void shouldCompareLatestDayBucketAgainstBaselineWindowForHeatmap() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 1_000L, 0.02, 500, "2026-05-05T10:00:00Z"),
                run("support-agent", "L3", "failed", 1_100L, 0.02, 500, "2026-05-06T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-28T10:00:00Z"),
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z")
        ));

        TrendsDriftDashboardQuery query = dashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                List.of("success_rate"),
                "day"
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    assertEquals(0, BigDecimal.valueOf(50).compareTo(kpi(response, "success_rate").value()));
                    TrendsDriftDashboardResponse.DriftHeatmapCellDto cell = response.driftHeatmap().rows().get(0).cells().get(0);
                    assertEquals(0, BigDecimal.ZERO.compareTo(cell.currentValue()));
                    assertEquals(0, BigDecimal.valueOf(100).compareTo(cell.baselineValue()));
                    assertEquals(Instant.parse("2026-05-06T00:00:00Z"), response.headerMeta().currentBucketStart());
                    assertEquals(Instant.parse("2026-05-07T00:00:00Z"), response.headerMeta().currentBucketEnd());
                    assertEquals(COMPARE_START, response.headerMeta().baselineWindowStart());
                    assertEquals(COMPARE_END, response.headerMeta().baselineWindowEnd());
                })
                .verifyComplete();
    }

    @Test
    void shouldCompareLatestHourBucketAgainstBaselineWindowForHeatmap() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        Instant start = Instant.parse("2026-05-06T09:00:00Z");
        Instant end = Instant.parse("2026-05-06T12:00:00Z");
        Instant compareStart = Instant.parse("2026-05-05T09:00:00Z");
        Instant compareEnd = Instant.parse("2026-05-05T12:00:00Z");
        when(runReadModelRepository.findRuns(start, end, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 1_000L, 0.02, 500, "2026-05-06T10:15:00Z"),
                run("support-agent", "L3", "failed", 1_100L, 0.02, 500, "2026-05-06T11:20:00Z")
        ));
        when(runReadModelRepository.findRuns(compareStart, compareEnd, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-05-05T09:30:00Z"),
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-05-05T10:30:00Z")
        ));

        TrendsDriftDashboardQuery query = dashboardQuery(
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                List.of("success_rate"),
                "hour"
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    assertEquals(0, BigDecimal.valueOf(50).compareTo(kpi(response, "success_rate").value()));
                    TrendsDriftDashboardResponse.DriftHeatmapCellDto cell = response.driftHeatmap().rows().get(0).cells().get(0);
                    assertEquals(0, BigDecimal.ZERO.compareTo(cell.currentValue()));
                    assertEquals(0, BigDecimal.valueOf(100).compareTo(cell.baselineValue()));
                    assertEquals(Instant.parse("2026-05-06T11:00:00Z"), response.headerMeta().currentBucketStart());
                    assertEquals(Instant.parse("2026-05-06T12:00:00Z"), response.headerMeta().currentBucketEnd());
                    assertEquals(compareStart, response.headerMeta().baselineWindowStart());
                    assertEquals(compareEnd, response.headerMeta().baselineWindowEnd());
                })
                .verifyComplete();
    }

    @Test
    void shouldMapAnomalyAlertLinkedRunsVerdictDistributionAndFallbackActions() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "failed", 1_200L, 0.03, 600, "2026-05-06T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z")
        ));
        TrendsDriftAnomalyReadRepository.DriftAnomalyRow anomaly = new TrendsDriftAnomalyReadRepository.DriftAnomalyRow(
                "anomaly-1",
                "signal_anomaly",
                "success_rate",
                "success_rate",
                "support-agent",
                BigDecimal.ZERO,
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(-3.2),
                BigDecimal.valueOf(0.91),
                "critical",
                "active",
                offset("2026-05-06T10:01:00Z"),
                offset("2026-05-06T10:15:00Z"),
                null,
                "[\"10000000-0000-0000-0000-000000000001\",\"10000000-0000-0000-0000-000000000002\"]",
                "[\"email\",\"slack\"]",
                "rolling_zscore_ewma",
                BigDecimal.valueOf(87.5)
        );
        when(anomalyReadRepository.findRelevantAnomalies(eq(projectId), eq(modelVersionId), any(), any(String[].class), any(), any(), eq(10_000)))
                .thenReturn(Flux.just(anomaly));
        when(auditService.getRecentProjectEvents(eq(projectId), eq(offset(COMPARE_START)), eq(offset(END)), eq(100)))
                .thenReturn(Flux.just(
                        auditEvent(projectId, "metric_definition", UUID.randomUUID(), "update", "qa-owner", "2026-05-06T09:30:00Z", Map.of("code", "success_rate")),
                        auditEvent(projectId, "evaluation_model_version", modelVersionId, "update_rules", "qa-owner", "2026-05-05T14:20:00Z", Map.of("rulesCount", 3)),
                        auditEvent(projectId, "metric_definition", UUID.randomUUID(), "update", "qa-owner", "2026-05-06T09:45:00Z", Map.of("code", "cost_per_run_usd"))
                ));

        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                null,
                "L3",
                List.of("success_rate"),
                null,
                null,
                "agent",
                "day",
                "success_rate",
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    TrendsDriftDashboardResponse.RegressionAnomalyRowDto regression = response.regressions().get(0);
                    assertEquals("anomaly-1", regression.anomalyId());
                    assertEquals("signal_anomaly", regression.anomalyType());
                    assertEquals(2, regression.linkedRunCount());
                    assertEquals(2, regression.relatedRunIds().size());
                    assertEquals("rolling_zscore_ewma", regression.detectionModel());
                    assertEquals(0, BigDecimal.valueOf(87.5).compareTo(regression.confidenceDeltaPct()));
                    assertEquals("high", regression.confidenceLabel());
                    assertNotNull(regression.baselineWindowLabel());
                    assertNotNull(regression.severityReason());
                    assertEquals("run-inspector", regression.drillDownParams().get("runInspectorPath").split("/")[2].split("\\?")[0]);

                    TrendsDriftDashboardResponse.SelectedDriftDto selected = response.selectedDrift();
                    assertNotNull(selected);
                    assertEquals("rolling_zscore_ewma", selected.detectionModel());
                    assertEquals(0, BigDecimal.valueOf(87.5).compareTo(selected.confidenceDeltaPct()));
                    assertFalse(selected.relatedLinks().isEmpty());
                    assertNotNull(selected.alertStatus());
                    assertEquals("anomaly-1", selected.alertStatus().sourceAlertId());
                    assertEquals("critical", selected.alertStatus().level());
                    assertEquals(List.of("email", "slack"), selected.alertStatus().channels());
                    assertTrue(selected.recommendedActions().isEmpty());
                    assertEquals(3, selected.verdictDistribution().size());
                    assertEquals(2, selected.recentChanges().size());
                    assertEquals("success_rate", selected.recentChanges().get(0).entityName());
                    assertEquals("evaluation_model_version", selected.recentChanges().get(1).entityType());
                    assertEquals(1L, selected.verdictDistribution().stream()
                            .filter(item -> "negative".equals(item.category()))
                            .findFirst()
                            .orElseThrow()
                            .currentCount());
                    assertEquals("answer_quality", response.driftHeatmap().metricGroups().get(0).groupCode());
                })
                .verifyComplete();
    }

    @Test
    void shouldExposeResolvedAlertStatusWhenAnomalyIsClosed() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "failed", 1_200L, 0.03, 600, "2026-05-06T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z")
        ));
        when(anomalyReadRepository.findRelevantAnomalies(eq(projectId), eq(modelVersionId), any(), any(String[].class), any(), any(), eq(10_000)))
                .thenReturn(Flux.just(anomaly(
                        "resolved-anomaly-1",
                        "success_rate",
                        "support-agent",
                        "high",
                        "resolved",
                        "2026-05-06T10:01:00Z",
                        "2026-05-06T10:15:00Z",
                        "[]",
                        "[\"email\"]"
                )));

        StepVerifier.create(service.getDashboard(dashboardQuery(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        List.of("success_rate"),
                        "day"
                )))
                .assertNext(response -> {
                    assertNotNull(response.selectedDrift());
                    assertNotNull(response.selectedDrift().alertStatus());
                    assertEquals("resolved-anomaly-1", response.selectedDrift().alertStatus().sourceAlertId());
                    assertEquals("resolved", response.selectedDrift().alertStatus().status());
                    assertEquals(List.of("email"), response.selectedDrift().alertStatus().channels());
                })
                .verifyComplete();
    }

    @Test
    void shouldDeduplicateStoredRecommendationsForSelectedDrift() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "failed", 1_200L, 0.03, 600, "2026-05-06T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z")
        ));
        when(recommendationService.getRecommendations(projectId, null, null, 100)).thenReturn(Flux.just(
                recommendation(null, Map.of("metricCode", "success_rate"), "Проверить деградацию"),
                recommendation("support-agent", Map.of("metricCode", "success_rate"), "Проверить деградацию"),
                recommendation("support-agent", Map.of("metricCode", "success_rate"), "Открыть проблемные запуски")
        ));

        StepVerifier.create(service.getDashboard(dashboardQuery(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        List.of("success_rate"),
                        "day"
                )))
                .assertNext(response -> {
                    assertNotNull(response.selectedDrift());
                    assertEquals(2, response.selectedDrift().recommendedActions().size());
                    assertEquals("Проверить деградацию", response.selectedDrift().recommendedActions().get(0).title());
                    assertEquals("Открыть проблемные запуски", response.selectedDrift().recommendedActions().get(1).title());
                })
                .verifyComplete();
    }

    @Test
    void shouldReportDataQualityWarningsForLowBaselineAndMixedSources() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(START, END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 1_200L, 0.03, 600, "2026-05-06T10:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 10_000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 900L, 0.02, 500, "2026-04-29T10:00:00Z")
        ));
        when(metricResultRepository.findForTrendsDrift(
                any(String[].class),
                eq(projectId),
                eq(modelVersionId),
                any(),
                eq(offset(START)),
                eq(offset(END)),
                eq(10_000)
        )).thenReturn(Flux.just(metricResult(
                projectId,
                modelVersionId,
                "support-agent",
                "policy_compliance",
                "Соблюдение политик",
                BigDecimal.valueOf(92),
                "2026-05-06T10:30:00Z"
        )));

        StepVerifier.create(service.getDashboard(dashboardQuery(
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        List.of("success_rate", "policy_compliance"),
                        "day"
                )))
                .assertNext(response -> {
                    assertEquals("full_data", response.dataQuality().status());
                    assertTrue(response.dataQuality().warnings().stream().anyMatch(warning -> warning.contains("меньше двух замеров")));
                    assertTrue(response.dataQuality().warnings().stream().anyMatch(warning -> warning.contains("исполнительные, оценочные")));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnValidEmptyDashboardWhenNoData() {
        when(runReadModelRepository.findRuns(START, END, null, 10_000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, null, 10_000)).thenReturn(Flux.empty());

        TrendsDriftDashboardQuery query = new TrendsDriftDashboardQuery(
                null,
                null,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                null,
                null,
                List.of("success_rate"),
                null,
                null,
                "agent",
                "day",
                null,
                null,
                "severity",
                "desc",
                0,
                10
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    assertEquals("no_data", response.dataQuality().status());
                    assertTrue(response.driftHeatmap().rows().isEmpty());
                    assertTrue(response.regressions().isEmpty());
                    assertEquals(0, response.pageMeta().total());
                })
                .verifyComplete();
    }

    private TrendsDriftDashboardResponse.KpiDto kpi(TrendsDriftDashboardResponse response, String key) {
        return response.kpis().stream()
                .filter(kpi -> key.equals(kpi.key()))
                .findFirst()
                .orElseThrow();
    }

    private TrendsDriftDashboardQuery dashboardQuery(
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            List<String> metricCodes,
            String interval
    ) {
        return new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                null,
                "L3",
                metricCodes,
                null,
                null,
                "agent",
                interval,
                metricCodes.isEmpty() ? null : metricCodes.get(0),
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );
    }

    private OffsetDateTime offset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private OffsetDateTime offset(String value) {
        return OffsetDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
    }

    private AgentOpsScorecard scorecardEntity() {
        return AgentOpsScorecard.builder()
                .id(UUID.randomUUID())
                .build();
    }

    private AgentOpsMetricDefinition metricDefinition(String code, String name, String unit, String direction) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .unit(unit)
                .direction(direction)
                .active(true)
                .build();
    }

    private ScorecardResponse scorecard(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            BigDecimal totalScore,
            String verdict,
            String calculatedAt,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores
    ) {
        OffsetDateTime timestamp = offset(calculatedAt);
        return ScorecardResponse.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .periodStart(timestamp.minusHours(1))
                .periodEnd(timestamp)
                .calculatedAt(timestamp)
                .totalScore(totalScore)
                .verdict(verdict)
                .metricScores(metricScores)
                .build();
    }

    private TrendsDriftAnomalyReadRepository.DriftAnomalyRow anomaly(
            String anomalyId,
            String metricCode,
            String agentName,
            String severity,
            String status,
            String firstDetectedAt,
            String lastDetectedAt,
            String relatedRunIdsJson,
            String channelsJson
    ) {
        return new TrendsDriftAnomalyReadRepository.DriftAnomalyRow(
                anomalyId,
                "signal_anomaly",
                metricCode,
                metricCode,
                agentName,
                BigDecimal.ZERO,
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(-2.4),
                BigDecimal.valueOf(0.7),
                severity,
                status,
                offset(firstDetectedAt),
                offset(lastDetectedAt),
                "resolved".equals(status) ? offset(lastDetectedAt) : null,
                relatedRunIdsJson,
                channelsJson,
                "rolling_zscore_ewma",
                BigDecimal.valueOf(64.2)
        );
    }

    private AgentOpsMetricResult metricResult(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String metricCode,
            String metricName,
            BigDecimal rawValue,
            String calculatedAt
    ) {
        return AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .agentName(agentName)
                .metricCode(metricCode)
                .metricName(metricName)
                .rawValue(rawValue)
                .calculatedAt(offset(calculatedAt))
                .build();
    }

    private AgentOpsAuditEventResponse auditEvent(
            UUID projectId,
            String entityType,
            UUID entityId,
            String action,
            String actor,
            String createdAt,
            Map<String, Object> details
    ) {
        return AgentOpsAuditEventResponse.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .entityType(entityType)
                .entityId(entityId)
                .action(action)
                .actor(actor)
                .details(details)
                .createdAt(offset(createdAt))
                .build();
    }

    private AgentRunReadModel run(
            String agentName,
            String agentLevel,
            String status,
            long durationMs,
            double cost,
            int tokens,
            String startedAt
    ) {
        return AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .agentLevel(agentLevel)
                .status(status)
                .durationMs(durationMs)
                .startedAt(OffsetDateTime.ofInstant(Instant.parse(startedAt), ZoneOffset.UTC))
                .modelName("gpt-5")
                .costUsd(cost)
                .totalTokens(tokens)
                .verdict(status)
                .build();
    }

    private RecommendationResponse recommendation(String agentName, Map<String, Object> expectedImpact, String title) {
        return RecommendationResponse.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .title(title)
                .description("Описание")
                .priority("high")
                .status("open")
                .expectedImpact(expectedImpact)
                .build();
    }
}
