package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricRiskDashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricRiskDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricRiskDashboardService dashboardService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new MetricRiskDashboardController(dashboardService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnMetricRiskDashboardAndCheckPermission() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(dashboardService.getDashboard(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                eq(Instant.parse("2026-04-15T00:00:00Z")),
                eq(Instant.parse("2026-04-22T00:00:00Z")),
                eq(Instant.parse("2026-04-08T00:00:00Z")),
                eq(Instant.parse("2026-04-15T00:00:00Z")),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                isNull(String.class),
                eq("5m"),
                eq(10)
        )).thenReturn(Mono.just(response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metrics/{metricCode}/risk-dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-04-15T00:00:00Z")
                        .queryParam("end", "2026-04-22T00:00:00Z")
                        .queryParam("compareStart", "2026-04-08T00:00:00Z")
                        .queryParam("compareEnd", "2026-04-15T00:00:00Z")
                        .queryParam("agentName", "support")
                        .queryParam("agentLevel", "L3")
                        .queryParam("scenarioPackageCode", "enterprise_faq")
                        .queryParam("environment", "production")
                        .queryParam("granularity", "5m")
                        .queryParam("limit", 10)
                        .build("hallucination_risk"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.headerMeta.metricCode").isEqualTo("hallucination_risk")
                .jsonPath("$.headerMeta.granularity").isEqualTo("5m")
                .jsonPath("$.summary.metricName").isEqualTo("Риск галлюцинаций")
                .jsonPath("$.thresholds.warning").isEqualTo(0.10)
                .jsonPath("$.status").isEqualTo("warning")
                .jsonPath("$.latestRuns[0].agentName").isEqualTo("Клиентский бот");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnMetricRiskDashboardRunsForBucketDrillDown() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(dashboardService.getDashboardRuns(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                eq(Instant.parse("2026-04-15T00:00:00Z")),
                eq(Instant.parse("2026-04-22T00:00:00Z")),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                isNull(String.class),
                eq(new BigDecimal("0.15")),
                eq(null),
                eq(false),
                eq(true),
                eq(true),
                eq(50)
        )).thenReturn(Mono.just(List.of(MetricRiskDashboardResponse.LatestRunDto.builder()
                .runId(UUID.randomUUID())
                .agentName("Клиентский бот")
                .formattedMetricValue("18%")
                .status("critical")
                .build())));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metrics/{metricCode}/risk-dashboard/runs")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-04-15T00:00:00Z")
                        .queryParam("end", "2026-04-22T00:00:00Z")
                        .queryParam("agentName", "support")
                        .queryParam("agentLevel", "L3")
                        .queryParam("scenarioPackageCode", "enterprise_faq")
                        .queryParam("environment", "production")
                        .queryParam("minValue", "0.15")
                        .queryParam("includeMin", false)
                        .queryParam("includeMax", true)
                        .queryParam("criticalOnly", true)
                        .queryParam("limit", 50)
                        .build("hallucination_risk"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].agentName").isEqualTo("Клиентский бот")
                .jsonPath("$[0].formattedMetricValue").isEqualTo("18%");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnP95LatencyDashboardShape() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(dashboardService.getDashboard(
                eq("p95_latency_sec"),
                eq(projectId),
                eq(modelVersionId),
                eq(Instant.parse("2026-05-18T00:00:00Z")),
                eq(Instant.parse("2026-05-18T23:59:59Z")),
                isNull(Instant.class),
                isNull(Instant.class),
                isNull(String.class),
                isNull(String.class),
                isNull(String.class),
                eq("production"),
                eq("gpt-4o"),
                eq("5m"),
                eq(20)
        )).thenReturn(Mono.just(p95Response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metrics/{metricCode}/risk-dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-05-18T00:00:00Z")
                        .queryParam("end", "2026-05-18T23:59:59Z")
                        .queryParam("environment", "production")
                        .queryParam("modelName", "gpt-4o")
                        .queryParam("granularity", "5m")
                        .build("p95_latency_sec"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.headerMeta.metricCode").isEqualTo("p95_latency_sec")
                .jsonPath("$.headerMeta.granularity").isEqualTo("5m")
                .jsonPath("$.summary.formattedValue").isEqualTo("4.28 s")
                .jsonPath("$.thresholds.formattedCritical").isEqualTo("5.00 s")
                .jsonPath("$.trend[0].sampleCount").isEqualTo(12)
                .jsonPath("$.distribution.buckets[0].label").isEqualTo("0-1s")
                .jsonPath("$.modelBreakdown[0].name").isEqualTo("gpt-4o")
                .jsonPath("$.tokenCorrelation.sampleSize").isEqualTo(40)
                .jsonPath("$.recommendedActions.length()").isEqualTo(0);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private MetricRiskDashboardResponse response(UUID projectId, UUID modelVersionId) {
        return MetricRiskDashboardResponse.builder()
                .headerMeta(MetricRiskDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-22T12:00:00Z"))
                        .metricCode("hallucination_risk")
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-04-15T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-22T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-08T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-15T00:00:00Z"))
                        .baselineFound(true)
                        .dataFreshness("metric_results_signals")
                        .granularity("5m")
                        .build())
                .summary(MetricRiskDashboardResponse.MetricSummaryDto.builder()
                        .metricCode("hallucination_risk")
                        .metricName("Риск галлюцинаций")
                        .currentValue(new BigDecimal("0.087"))
                        .formattedValue("8.7%")
                        .status("warning")
                        .statusReasons(List.of("Значение выше целевого уровня."))
                        .build())
                .thresholds(MetricRiskDashboardResponse.MetricThresholdsDto.builder()
                        .target(new BigDecimal("0.05"))
                        .warning(new BigDecimal("0.10"))
                        .critical(new BigDecimal("0.15"))
                        .unit("ratio")
                        .direction("lower_is_better")
                        .build())
                .status("warning")
                .hardGate(MetricRiskDashboardResponse.HardGateDto.builder()
                        .enabled(true)
                        .passed(true)
                        .failThreshold(new BigDecimal("0.15"))
                        .build())
                .trend(List.of())
                .distribution(MetricRiskDashboardResponse.DistributionDto.builder().buckets(List.of()).build())
                .agentBreakdown(List.of())
                .scenarioPackageBreakdown(List.of())
                .baselineComparison(List.of())
                .latestRuns(List.of(MetricRiskDashboardResponse.LatestRunDto.builder()
                        .agentName("Клиентский бот")
                        .status("warning")
                        .build()))
                .sourceSignals(List.of())
                .affectedProfiles(List.of())
                .relatedMetrics(List.of())
                .anomalies(List.of())
                .recommendedActions(List.of())
                .pageMeta(MetricRiskDashboardResponse.PageMetaDto.builder()
                        .limit(10)
                        .returnedLatestRuns(1)
                        .totalMetricResults(1)
                        .build())
                .build();
    }

    private MetricRiskDashboardResponse p95Response(UUID projectId, UUID modelVersionId) {
        return MetricRiskDashboardResponse.builder()
                .headerMeta(MetricRiskDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-05-18T12:00:00Z"))
                        .metricCode("p95_latency_sec")
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-05-18T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-05-18T23:59:59Z"))
                        .baselineFound(true)
                        .dataFreshness("обновлено 2 мин. назад")
                        .granularity("5m")
                        .build())
                .summary(MetricRiskDashboardResponse.MetricSummaryDto.builder()
                        .metricCode("p95_latency_sec")
                        .metricName("p95-задержка ответа")
                        .currentValue(new BigDecimal("4.28"))
                        .formattedValue("4.28 s")
                        .baselineValue(new BigDecimal("2.50"))
                        .deltaPercent(new BigDecimal("71.4"))
                        .formattedDeltaPercent("+71.4%")
                        .deltaDirection("degraded")
                        .status("warning")
                        .statusReasons(List.of("p95 выше warning-порога"))
                        .build())
                .thresholds(MetricRiskDashboardResponse.MetricThresholdsDto.builder()
                        .target(new BigDecimal("3.00"))
                        .warning(new BigDecimal("3.50"))
                        .critical(new BigDecimal("5.00"))
                        .formattedTarget("3.00 s")
                        .formattedWarning("3.50 s")
                        .formattedCritical("5.00 s")
                        .unit("sec")
                        .direction("lower_is_better")
                        .build())
                .status("warning")
                .hardGate(MetricRiskDashboardResponse.HardGateDto.builder()
                        .enabled(true)
                        .passed(true)
                        .failThreshold(new BigDecimal("5.00"))
                        .formattedFailThreshold("5.00 s")
                        .build())
                .trend(List.of(MetricRiskDashboardResponse.TrendPointDto.builder()
                        .timestamp(OffsetDateTime.parse("2026-05-18T15:35:00Z"))
                        .value(new BigDecimal("4.28"))
                        .formattedValue("4.28 s")
                        .movingAverageValue(new BigDecimal("4.12"))
                        .formattedMovingAverageValue("4.12 s")
                        .status("warning")
                        .sampleCount(12)
                        .build()))
                .distribution(MetricRiskDashboardResponse.DistributionDto.builder()
                        .buckets(List.of(
                                MetricRiskDashboardResponse.DistributionBucketDto.builder()
                                        .code("latency_0_1s")
                                        .label("0-1s")
                                        .count(4)
                                        .percent(new BigDecimal("4.0"))
                                        .status("pass")
                                        .build(),
                                MetricRiskDashboardResponse.DistributionBucketDto.builder()
                                        .code("latency_5_6s")
                                        .label("5-6s")
                                        .count(2)
                                        .percent(new BigDecimal("2.0"))
                                        .status("critical")
                                        .criticalRunCount(2)
                                        .build()
                        ))
                        .build())
                .agentBreakdown(List.of())
                .modelBreakdown(List.of(MetricRiskDashboardResponse.BreakdownRowDto.builder()
                        .entityType("model")
                        .code("gpt-4o")
                        .name("gpt-4o")
                        .formattedCurrentValue("4.91 s")
                        .status("warning")
                        .runCount(40)
                        .build()))
                .scenarioPackageBreakdown(List.of())
                .baselineComparison(List.of())
                .latestRuns(List.of())
                .sourceSignals(List.of())
                .affectedProfiles(List.of())
                .relatedMetrics(List.of())
                .anomalies(List.of(MetricRiskDashboardResponse.MetricAnomalyDto.builder()
                        .code("critical_tail_runs")
                        .title("Критический хвост задержки")
                        .severity("high")
                        .build()))
                .tokenCorrelation(MetricRiskDashboardResponse.TokenCorrelationDto.builder()
                        .coefficientType("spearman")
                        .sampleSize(40)
                        .sufficientData(true)
                        .build())
                .recommendedActions(List.of())
                .pageMeta(MetricRiskDashboardResponse.PageMetaDto.builder()
                        .limit(20)
                        .returnedLatestRuns(0)
                        .totalMetricResults(40)
                        .build())
                .build();
    }
}
