package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentMetricsDashboardService;
import com.svedentsov.qa.agentops.application.service.AgentMetricsEvaluationRunService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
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
class AgentMetricsDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentMetricsDashboardService dashboardService;

    @Mock
    private AgentMetricsEvaluationRunService evaluationRunService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new AgentMetricsDashboardController(dashboardService, evaluationRunService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnAgentMetricsDashboardAndCheckPermission() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(dashboardService.getDashboard(
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq("L3"),
                eq("warn"),
                eq("support"),
                eq("score"),
                eq("asc"),
                eq(0),
                eq(10)
        )).thenReturn(Mono.just(response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/agents/metrics-dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-04-15T00:00:00Z")
                        .queryParam("end", "2026-04-22T00:00:00Z")
                        .queryParam("compareStart", "2026-04-08T00:00:00Z")
                        .queryParam("compareEnd", "2026-04-15T00:00:00Z")
                        .queryParam("agentLevel", "L3")
                        .queryParam("verdict", "warn")
                        .queryParam("agentName", "support")
                        .queryParam("sortBy", "score")
                        .queryParam("sortDirection", "asc")
                        .queryParam("limit", "10")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.headerMeta.projectId").isEqualTo(projectId.toString())
                .jsonPath("$.kpis[0].key").isEqualTo("overall_score")
                .jsonPath("$.agents[0].agentName").isEqualTo("support-agent")
                .jsonPath("$.hardGateSummary.totalViolations").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private AgentMetricsDashboardResponse response(UUID projectId, UUID modelVersionId) {
        return AgentMetricsDashboardResponse.builder()
                .headerMeta(AgentMetricsDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-22T12:00:00Z"))
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-04-15T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-22T00:00:00Z"))
                        .compareStart(Instant.parse("2026-04-08T00:00:00Z"))
                        .compareEnd(Instant.parse("2026-04-15T00:00:00Z"))
                        .baselineFound(true)
                        .dataFreshness("scorecard_runtime")
                        .build())
                .kpis(List.of(AgentMetricsDashboardResponse.KpiDto.builder()
                        .key("overall_score")
                        .title("Итоговый балл")
                        .value(BigDecimal.valueOf(82))
                        .formattedValue("82")
                        .severity("good")
                        .build()))
                .levelSummaries(List.of())
                .agents(List.of(AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                        .agentName("support-agent")
                        .agentLevel("L3")
                        .score(BigDecimal.valueOf(82))
                        .verdict("warn")
                        .build()))
                .topRisks(List.of())
                .degradingMetrics(List.of())
                .recommendedActions(List.of())
                .hardGateSummary(AgentMetricsDashboardResponse.HardGateSummaryDto.builder()
                        .totalViolations(1)
                        .highestSeverity("high")
                        .violatingAgents(List.of("support-agent"))
                        .violatingMetrics(List.of("policy"))
                        .items(List.of())
                        .build())
                .pageMeta(AgentMetricsDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(10)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build();
    }
}
