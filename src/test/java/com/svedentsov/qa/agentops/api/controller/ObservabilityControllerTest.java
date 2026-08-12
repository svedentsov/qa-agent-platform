package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.service.ObservabilityDashboardService;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ObservabilityDashboardService dashboardService;

    @Mock
    private MetricService metricService;

    @BeforeEach
    void setUp() {
        ObservabilityController controller = new ObservabilityController(dashboardService, metricService);
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnDashboardWhenQueryIsValid() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .kpis(List.of())
                .costTrend(List.of())
                .latencyTrend(List.of())
                .agentGroupCost(List.of())
                .modelComparison(List.of())
                .runs(List.of())
                .costAnomalies(List.of())
                .efficiencyRecommendations(List.of())
                .build();

        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(response));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("scope", "push-quality")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.headerMeta.autoRefreshSeconds").isEqualTo(60)
                .jsonPath("$.headerMeta.generatedAt").exists()
                .jsonPath("$.kpis").isArray()
                .jsonPath("$.costTrend").isArray()
                .jsonPath("$.latencyTrend").isArray()
                .jsonPath("$.runs").isArray();

        verify(dashboardService).getCostPerformanceDashboard(argThat(query ->
                "push-quality".equals(query.scope())));
    }

    @Test
    void shouldReturnBadRequestWhenValidationFails() {
        when(dashboardService.getCostPerformanceDashboard(any()))
                .thenReturn(Mono.error(new IllegalArgumentException("bad query")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance")
                        .queryParam("start", "2026-04-08T00:00:00Z")
                        .queryParam("end", "2026-04-01T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnContractRequiredBlocks() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .kpis(List.of())
                .costTrend(List.of())
                .latencyTrend(List.of())
                .agentGroupCost(List.of())
                .modelComparison(List.of())
                .runs(List.of())
                .budget(CostPerformanceDashboardResponse.BudgetDto.builder()
                        .monthlyBudgetUsd(1000)
                        .usedBudgetUsd(100)
                        .usagePercent(10)
                        .monthlyTokenBudget(10000)
                        .usedTokens(1000)
                        .tokenUsagePercent(10)
                        .warningThresholdPercent(85)
                        .criticalThresholdPercent(95)
                        .budgetSource("configured")
                        .build())
                .tokenCompliance(CostPerformanceDashboardResponse.TokenComplianceDto.builder()
                        .inLimitPercent(96)
                        .inLimitTokens(960)
                        .overLimitTokens(40)
                        .build())
                .costAnomalies(List.of())
                .efficiencyRecommendations(List.of())
                .efficiencyIndex(CostPerformanceDashboardResponse.EfficiencyIndexDto.builder()
                        .totalScore(80)
                        .costScore(78)
                        .performanceScore(82)
                        .reliabilityScore(81)
                        .verdict("Good")
                        .build())
                .build();

        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(response));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.budget.monthlyBudgetUsd").isEqualTo(1000)
                .jsonPath("$.budget.warningThresholdPercent").isEqualTo(85)
                .jsonPath("$.budget.budgetSource").isEqualTo("configured")
                .jsonPath("$.tokenCompliance.inLimitPercent").isEqualTo(96)
                .jsonPath("$.efficiencyIndex.totalScore").isEqualTo(80);
    }
}
