package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

    private AgentMetricsDashboardService service;

    @BeforeEach
    void setUp() {
        service = new AgentMetricsDashboardService(
                scorecardRepository,
                runReadModelRepository,
                scorecardService,
                new AgentMetricsLatencyCalculator(),
                new AgentMetricsRiskService(),
                new AgentMetricsRecommendationBuilder()
        );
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
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(COMPARE_START), offset(COMPARE_END), 5000))
                .thenReturn(Flux.just(baselineEntity));
        when(scorecardService.mapScorecard(currentEntity)).thenReturn(currentScorecard);
        when(scorecardService.mapScorecard(baselineEntity)).thenReturn(baselineScorecard);
        when(runReadModelRepository.findRuns(START, END, projectId, 5000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 2_000L, 1.0, 100, "2026-04-20T10:00:00Z"),
                run("support-agent", "L3", "failed", 3_000L, 2.0, 200, "2026-04-20T11:00:00Z")
        ));
        when(runReadModelRepository.findRuns(COMPARE_START, COMPARE_END, projectId, 5000)).thenReturn(Flux.just(
                run("support-agent", "L3", "success", 1_000L, 1.0, 100, "2026-04-14T10:00:00Z")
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
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertTrue(response.headerMeta().baselineFound());
                    assertEquals("scorecard_runtime", response.headerMeta().dataFreshness());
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
        when(scorecardRepository.findLatestPerAgent(projectId, modelVersionId, offset(fallbackStart), offset(start), 5000))
                .thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(start, end, projectId, 5000)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(fallbackStart, start, projectId, 5000)).thenReturn(Flux.empty());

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
                        0,
                        10
                ))
                .assertNext(response -> {
                    assertFalse(response.headerMeta().baselineFound());
                    assertEquals(fallbackStart, response.headerMeta().compareStart());
                    assertEquals(start, response.headerMeta().compareEnd());
                    assertEquals("empty", response.headerMeta().dataFreshness());
                    assertEquals(0, response.pageMeta().total());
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
        return ScorecardResponse.builder()
                .id(id)
                .projectId(projectId)
                .agentName(agentName)
                .agentLevel(agentLevel)
                .totalScore(BigDecimal.valueOf(score))
                .verdict(verdict)
                .metricScores(metrics)
                .hardGateResults(hardGates)
                .calculatedAt(OffsetDateTime.parse("2026-04-22T10:00:00Z"))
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
            String agentName,
            String agentLevel,
            String status,
            Long durationMs,
            double costUsd,
            int totalTokens,
            String startedAt
    ) {
        return AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .agentLevel(agentLevel)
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
