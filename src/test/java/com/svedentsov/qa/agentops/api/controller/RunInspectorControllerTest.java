package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunInspectorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunInspectorControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RunInspectorService runInspectorService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new RunInspectorController(runInspectorService, permissionService)).build();
    }

    @Test
    void shouldReturnRunInspector() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(runInspectorService.getRunInspector(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                eq("response_time"),
                eq("responsiveness"),
                eq(true)
        )).thenReturn(Mono.just(response(runId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/inspector")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("selectedSignalCode", "response_time")
                        .queryParam("selectedMetricCode", "responsiveness")
                        .queryParam("includeTracePayload", true)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runHeader.runId").isEqualTo(runId.toString())
                .jsonPath("$.rawSignals[0].code").isEqualTo("response_time")
                .jsonPath("$.metricsImpact[0].metricCode").isEqualTo("responsiveness")
                .jsonPath("$.scoreImpact.adjustedScore").isEqualTo(0.53);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private RunInspectorResponse response(UUID runId) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .status("completed")
                        .agentName("SupportAgent")
                        .adjustedScore(BigDecimal.valueOf(0.53))
                        .confidence(BigDecimal.valueOf(0.63))
                        .verdict("WARN")
                        .build())
                .tabs(List.of(RunInspectorResponse.TabSummaryDto.builder()
                        .code("raw_signals")
                        .label("Raw Signals")
                        .count(1)
                        .status("ready")
                        .build()))
                .rawSignals(List.of(RunInspectorResponse.SignalValueDto.builder()
                        .code("response_time")
                        .signalType("raw")
                        .numericValue(BigDecimal.valueOf(1450))
                        .usedMetricCodes(List.of("responsiveness"))
                        .build()))
                .derivedSignals(List.of())
                .traceEvents(List.of())
                .toolCalls(List.of())
                .evidence(List.of())
                .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricCode("responsiveness")
                        .metricName("Responsiveness")
                        .normalizedScore(BigDecimal.valueOf(0.71))
                        .signalCodes(List.of("response_time"))
                        .build()))
                .anomalies(List.of())
                .missingSignals(List.of())
                .scoreImpact(RunInspectorResponse.ScoreImpactDto.builder()
                        .baseScore(BigDecimal.valueOf(0.78))
                        .anomalyPenalty(BigDecimal.valueOf(-0.12))
                        .missingSignalPenalty(BigDecimal.valueOf(-0.05))
                        .adjustedScore(BigDecimal.valueOf(0.53))
                        .items(List.of())
                        .build())
                .confidenceImpact(RunInspectorResponse.ConfidenceImpactDto.builder()
                        .finalConfidence(BigDecimal.valueOf(0.63))
                        .build())
                .recommendations(List.of())
                .selectedContext(RunInspectorResponse.SelectedContextDto.builder()
                        .selectedSignalCode("response_time")
                        .selectedMetricCode("responsiveness")
                        .traceEvents(List.of())
                        .evidence(List.of())
                        .notes(List.of())
                        .build())
                .build();
    }
}
