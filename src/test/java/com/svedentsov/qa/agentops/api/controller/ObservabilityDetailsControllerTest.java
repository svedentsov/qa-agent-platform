package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.service.ObservabilityDashboardService;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityDetailsControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ObservabilityDashboardService dashboardService;

    @Mock
    private MetricService metricService;

    @BeforeEach
    void setUp() {
        ObservabilityDetailsController controller = new ObservabilityDetailsController(dashboardService, metricService);
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnAnomalies() {
        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(sampleResponse()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/anomalies")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].title").isEqualTo("Spike")
                .jsonPath("$[0].severity").isEqualTo("HIGH");
    }

    @Test
    void shouldReturnRecommendations() {
        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(sampleResponse()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/recommendations")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].title").isEqualTo("Switch model")
                .jsonPath("$[0].estimatedSavingsUsd").isEqualTo(1200.0);
    }

    @Test
    void shouldReturnRunsWithLimit() {
        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(sampleResponse()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/runs")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("limit", "1")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].runId").isEqualTo("run-1");
    }

    @Test
    void shouldReturnBadRequestWhenValidationFails() {
        when(dashboardService.getCostPerformanceDashboard(any()))
                .thenReturn(Mono.error(new IllegalArgumentException("bad query")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/anomalies")
                        .queryParam("start", "2026-04-08T00:00:00Z")
                        .queryParam("end", "2026-04-01T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnEfficiencyIndex() {
        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(sampleResponse()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/efficiency-index")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalScore").isEqualTo(82)
                .jsonPath("$.verdict").isEqualTo("Good");
    }

    private CostPerformanceDashboardResponse sampleResponse() {
        return CostPerformanceDashboardResponse.builder()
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
                .runs(List.of(
                        CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                                .runId("run-1")
                                .startedAt(Instant.parse("2026-04-05T10:00:00Z"))
                                .agentName("Agent A")
                                .agentLevel("L4")
                                .modelName("gpt-4o")
                                .status("SUCCESS")
                                .durationMs(1000L)
                                .costUsd(0.1)
                                .totalTokens(1200)
                                .build(),
                        CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                                .runId("run-2")
                                .startedAt(Instant.parse("2026-04-05T11:00:00Z"))
                                .agentName("Agent B")
                                .agentLevel("L3")
                                .modelName("gpt-4.1")
                                .status("SUCCESS")
                                .durationMs(1200L)
                                .costUsd(0.2)
                                .totalTokens(1400)
                                .build()
                ))
                .costAnomalies(List.of(
                        CostPerformanceDashboardResponse.CostAnomalyDto.builder()
                                .title("Spike")
                                .metricName("cost")
                                .currentValue(100.0)
                                .deviationPercent(40.0)
                                .severity("HIGH")
                                .build()
                ))
                .efficiencyRecommendations(List.of(
                        CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                                .title("Switch model")
                                .description("Use cheaper model for simple requests")
                                .type("cost")
                                .estimatedSavingsUsd(1200.0)
                                .impactPercent(12.5)
                                .build()
                ))
                .efficiencyIndex(CostPerformanceDashboardResponse.EfficiencyIndexDto.builder()
                        .totalScore(82)
                        .costScore(79)
                        .performanceScore(85)
                        .reliabilityScore(84)
                        .verdict("Good")
                        .build())
                .build();
    }
}
