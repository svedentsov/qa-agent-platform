package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.TrendsDriftDashboardResponse;
import com.svedentsov.qa.agentops.application.query.TrendsDriftDashboardQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.TrendsDriftDashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrendsDriftDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private TrendsDriftDashboardService dashboardService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new TrendsDriftDashboardController(dashboardService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnTrendsDriftDashboardAndCheckPermission() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        TrendsDriftDashboardQuery expectedQuery = new TrendsDriftDashboardQuery(
                projectId,
                modelVersionId,
                Instant.parse("2026-04-30T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                Instant.parse("2026-04-23T00:00:00Z"),
                Instant.parse("2026-04-30T00:00:00Z"),
                "support",
                "L3",
                List.of("success_rate", "p95_latency_sec"),
                "high",
                "active",
                "agent",
                "day",
                "success_rate",
                "support-agent",
                "severity",
                "desc",
                0,
                25
        );
        when(dashboardService.getDashboard(eq(expectedQuery))).thenReturn(Mono.just(response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/agents/trends-drift-dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-04-30T00:00:00Z")
                        .queryParam("end", "2026-05-07T00:00:00Z")
                        .queryParam("compareStart", "2026-04-23T00:00:00Z")
                        .queryParam("compareEnd", "2026-04-30T00:00:00Z")
                        .queryParam("agentName", "support")
                        .queryParam("agentLevel", "L3")
                        .queryParam("metricCodes", "success_rate", "p95_latency_sec")
                        .queryParam("severity", "high")
                        .queryParam("status", "active")
                        .queryParam("selectedMetricCode", "success_rate")
                        .queryParam("selectedAgentName", "support-agent")
                        .queryParam("limit", 25)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.headerMeta.projectId").isEqualTo(projectId.toString())
                .jsonPath("$.kpis[0].key").isEqualTo("success_rate")
                .jsonPath("$.driftHeatmap.rows[0].cells[0].severity").isEqualTo("high")
                .jsonPath("$.selectedDrift.metricCode").isEqualTo("success_rate");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(dashboardService).getDashboard(eq(expectedQuery));
    }

    private TrendsDriftDashboardResponse response(UUID projectId, UUID modelVersionId) {
        return TrendsDriftDashboardResponse.builder()
                .headerMeta(TrendsDriftDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-05-07T10:00:00Z"))
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-04-30T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-05-07T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-23T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-30T00:00:00Z"))
                        .baselineFound(true)
                        .dataFreshness("fresh")
                        .dataQualityStatus("full_data")
                        .dataQualityWarnings(List.of())
                        .selectedMetricCode("success_rate")
                        .selectedAgentName("support-agent")
                        .build())
                .filters(TrendsDriftDashboardResponse.FilterStateDto.builder()
                        .metricCodes(List.of("success_rate"))
                        .availableMetricCodes(List.of("success_rate"))
                        .availableAgentNames(List.of("support-agent"))
                        .availableAgentLevels(List.of("L3"))
                        .availableSeverities(List.of("high"))
                        .availableStatuses(List.of("active"))
                        .build())
                .kpis(List.of(TrendsDriftDashboardResponse.KpiDto.builder()
                        .key("success_rate")
                        .title("Доля успешных запусков")
                        .value(BigDecimal.valueOf(86.1))
                        .formattedValue("86.1%")
                        .severity("high")
                        .build()))
                .metricTrends(List.of())
                .driftHeatmap(TrendsDriftDashboardResponse.DriftHeatmapDto.builder()
                        .metricCodes(List.of("success_rate"))
                        .metricNames(List.of("Доля успешных запусков"))
                        .rows(List.of(TrendsDriftDashboardResponse.DriftHeatmapRowDto.builder()
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .maxSeverity("high")
                                .cells(List.of(TrendsDriftDashboardResponse.DriftHeatmapCellDto.builder()
                                        .agentName("support-agent")
                                        .agentLevel("L3")
                                        .metricCode("success_rate")
                                .metricName("Доля успешных запусков")
                                        .severity("high")
                                        .status("active")
                                        .build()))
                                .build()))
                        .build())
                .regressions(List.of())
                .selectedDrift(TrendsDriftDashboardResponse.SelectedDriftDto.builder()
                        .title("Дрейф: доля успешных запусков")
                        .metricCode("success_rate")
                        .metricName("Доля успешных запусков")
                        .agentName("support-agent")
                        .severity("high")
                        .status("active")
                        .recommendedActions(List.of())
                        .affectedAgents(List.of())
                        .verdictChanges(List.of())
                        .build())
                .dataQuality(TrendsDriftDashboardResponse.DataQualityDto.builder()
                        .status("full_data")
                        .currentSampleCount(10)
                        .baselineSampleCount(10)
                        .baselineFound(true)
                        .warnings(List.of())
                        .notes(List.of())
                        .build())
                .pageMeta(TrendsDriftDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(25)
                        .returned(0)
                        .total(0)
                        .hasMore(false)
                        .build())
                .build();
    }
}
