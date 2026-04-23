package com.svedentsov.qa.agentops.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.service.DashboardExportService;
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
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityExportControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ObservabilityDashboardService dashboardService;

    @Mock
    private DashboardExportService exportService;

    @Mock
    private MetricService metricService;

    @BeforeEach
    void setUp() {
        ObservabilityExportController controller = new ObservabilityExportController(
                dashboardService,
                exportService,
                new ObjectMapper().findAndRegisterModules(),
                metricService
        );
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldExportCsv() {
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
        when(exportService.toCsv(any())).thenReturn("section,key,title,value,unit,deltaPercent");

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance/export")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("format", "csv")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/csv")
                .expectHeader().valueMatches("Content-Disposition", ".*agentops-observability\\.csv.*");
    }

    @Test
    void shouldExportJson() {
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
                        .path("/api/v1/agentops/observability/cost-performance/export")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("format", "json")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("application/json")
                .expectHeader().valueMatches("Content-Disposition", ".*agentops-observability\\.json.*")
                .expectBody()
                .jsonPath("$.headerMeta.autoRefreshSeconds").isEqualTo(60);
    }

    @Test
    void shouldExportCsvViaPost() {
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
        when(exportService.toCsv(any())).thenReturn("section,key,title,value,unit,deltaPercent");

        webTestClient.post()
                .uri("/api/v1/agentops/observability/export")
                .bodyValue(Map.of(
                        "start", "2026-04-01T00:00:00Z",
                        "end", "2026-04-08T00:00:00Z",
                        "format", "csv",
                        "granularity", "day"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/csv")
                .expectHeader().valueMatches("Content-Disposition", ".*agentops-observability\\.csv.*");
    }

    @Test
    void shouldExportXlsx() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .build();

        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(response));
        when(exportService.toXlsx(any())).thenReturn(new byte[]{1, 2, 3});

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance/export")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("format", "xlsx")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .expectHeader().valueMatches("Content-Disposition", ".*agentops-observability\\.xlsx.*");
    }

    @Test
    void shouldExportPdf() {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .build();

        when(dashboardService.getCostPerformanceDashboard(any())).thenReturn(Mono.just(response));
        when(exportService.toPdf(any())).thenReturn(new byte[]{1, 2, 3});

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance/export")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("format", "pdf")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("application/pdf")
                .expectHeader().valueMatches("Content-Disposition", ".*agentops-observability\\.pdf.*");
    }
}
