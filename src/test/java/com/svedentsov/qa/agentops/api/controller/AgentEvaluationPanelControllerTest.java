package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.application.service.AgentEvaluationPanelService;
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentEvaluationPanelControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentEvaluationPanelService panelService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new AgentEvaluationPanelController(panelService, permissionService))
                .build();
    }

    @Test
    void shouldRejectInvalidRunId() {
        webTestClient.get()
                .uri("/api/v1/agentops/runs/not-a-uuid/evaluation-panel")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnEvaluationPanel() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        Instant start = Instant.parse("2026-04-20T00:00:00Z");
        Instant end = Instant.parse("2026-04-28T00:00:00Z");
        Instant compareStart = Instant.parse("2026-04-12T00:00:00Z");
        Instant compareEnd = Instant.parse("2026-04-20T00:00:00Z");

        when(panelService.getPanel(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                eq(start),
                eq(end),
                eq(compareStart),
                eq(compareEnd),
                eq("response_time"),
                eq("responsiveness"),
                eq(true)
        )).thenReturn(Mono.just(response(runId, modelVersionId, projectId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/evaluation-panel")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("start", start)
                        .queryParam("end", end)
                        .queryParam("compareStart", compareStart)
                        .queryParam("compareEnd", compareEnd)
                        .queryParam("selectedSignalCode", "response_time")
                        .queryParam("selectedMetricCode", "responsiveness")
                        .queryParam("includeTracePayload", true)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.header.modelVersionId").isEqualTo(modelVersionId.toString())
                .jsonPath("$.kpis[0].key").isEqualTo("overall_score")
                .jsonPath("$.verdictRail.regressionRisk.status").isEqualTo("warn")
                .jsonPath("$.verdictRail.canApproveBaseline").isEqualTo(false);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private AgentEvaluationPanelResponse response(UUID runId, UUID modelVersionId, UUID projectId) {
        return AgentEvaluationPanelResponse.builder()
                .header(AgentEvaluationPanelResponse.HeaderDto.builder()
                        .runId(runId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .agentName("workflow-orchestrator")
                        .agentLevel("L4")
                        .status("completed")
                        .verdict("WARN")
                        .totalScore(BigDecimal.valueOf(78.6))
                        .build())
                .context(AgentEvaluationPanelResponse.ContextDto.builder()
                        .periodStart(OffsetDateTime.parse("2026-04-20T00:00:00Z"))
                        .periodEnd(OffsetDateTime.parse("2026-04-28T00:00:00Z"))
                        .compareStart(OffsetDateTime.parse("2026-04-12T00:00:00Z"))
                        .compareEnd(OffsetDateTime.parse("2026-04-20T00:00:00Z"))
                        .selectedSignalCode("response_time")
                        .selectedMetricCode("responsiveness")
                        .includeTracePayload(true)
                        .baselineFound(true)
                        .dataQualityStatus("partial_data")
                        .dataQualityWarnings(List.of())
                        .build())
                .agentCatalog(List.of())
                .kpis(List.of(AgentEvaluationPanelResponse.KpiDto.builder()
                        .key("overall_score")
                        .title("Общий балл")
                        .value(BigDecimal.valueOf(78.6))
                        .formattedValue("78.6 /100")
                        .severity("warn")
                        .build()))
                .secondaryMetrics(List.of())
                .baselineComparison(List.of())
                .metricProfile(AgentEvaluationPanelResponse.MetricProfileDto.builder()
                        .axes(List.of())
                        .baselineAxes(List.of())
                        .build())
                .trends(AgentEvaluationPanelResponse.TrendPanelDto.builder()
                        .series(List.of())
                        .build())
                .qualityChecks(List.of())
                .trace(AgentEvaluationPanelResponse.TracePanelDto.builder()
                        .summary(AgentEvaluationPanelResponse.TraceSummaryDto.builder()
                                .eventCount(0)
                                .toolCallCount(0)
                                .status("passed")
                                .build())
                        .timeline(List.of())
                        .toolCalls(List.of())
                        .build())
                .dataTabs(AgentEvaluationPanelResponse.DataTabsDto.builder()
                        .input(java.util.Map.of())
                        .output(java.util.Map.of())
                        .rawSignals(List.of())
                        .derivedSignals(List.of())
                        .metricsImpact(List.of())
                        .extractedSignals(List.of())
                        .build())
                .artifacts(List.of())
                .runHistory(List.of())
                .failedAssertions(List.of())
                .scenarioCoverage(AgentEvaluationPanelResponse.ScenarioCoverageDto.builder()
                        .total(0)
                        .passed(0)
                        .warning(0)
                        .failed(0)
                        .metricColumns(List.of())
                        .rows(List.of())
                        .build())
                .recommendations(List.of())
                .relatedEntities(AgentEvaluationPanelResponse.RelatedEntitiesDto.builder()
                        .requirements(List.of())
                        .testCases(List.of())
                        .documents(List.of())
                        .tools(List.of())
                        .childAgents(List.of())
                        .build())
                .verdictRail(AgentEvaluationPanelResponse.VerdictRailDto.builder()
                        .verdict("WARN")
                        .status("requires_attention")
                        .score(BigDecimal.valueOf(78.6))
                        .maxScore(BigDecimal.valueOf(100))
                        .title("Требует внимания")
                        .message("Проверьте регрессионные отклонения перед утверждением этого прогона как базового.")
                        .canApproveBaseline(false)
                        .regressionRisk(AgentEvaluationPanelResponse.RegressionRiskDto.builder()
                                .value(BigDecimal.valueOf(42))
                                .status("warn")
                                .label("Умеренный")
                                .formula("score_drop*0.35 + hard_gates*0.30 + quality_checks*0.20 + dashboard_risk*0.15")
                                .blockers(List.of("Оценка снизилась на 6 п. относительно базового прогона"))
                                .build())
                        .blockers(List.of("Оценка снизилась на 6 п. относительно базового прогона"))
                        .weightedScores(List.of())
                        .build())
                .pageMeta(AgentEvaluationPanelResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                        .kpiCount(1)
                        .checkCount(0)
                        .failedAssertionCount(0)
                        .artifactCount(0)
                        .runHistoryCount(0)
                        .build())
                .build();
    }
}
