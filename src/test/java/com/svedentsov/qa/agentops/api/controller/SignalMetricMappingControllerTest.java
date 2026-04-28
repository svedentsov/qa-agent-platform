package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalMetricMappingExplainRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalMetricMappingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalMetricMappingControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private SignalMetricMappingService signalMetricMappingService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new SignalMetricMappingController(signalMetricMappingService, permissionService))
                .build();
    }

    @Test
    void shouldReturnSignalMetricMappings() {
        UUID modelVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(signalMetricMappingService.getMappings(
                eq("hallucination"),
                eq("quality"),
                eq("Safety"),
                eq("active"),
                eq(true),
                eq(modelVersionId),
                eq(runId),
                any(),
                eq("support-agent"),
                eq("L4"),
                eq("hallucination_rate__hallucination_risk"),
                eq(5),
                eq(25),
                eq("weight")
        )).thenReturn(Mono.just(response()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/signal-metric-mappings")
                        .queryParam("query", "hallucination")
                        .queryParam("metricGroup", "quality")
                        .queryParam("domain", "Safety")
                        .queryParam("status", "active")
                        .queryParam("includeInactive", true)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("runId", runId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("agentLevel", "L4")
                        .queryParam("selectedMappingId", "hallucination_rate__hallucination_risk")
                        .queryParam("offset", 5)
                        .queryParam("limit", 25)
                        .queryParam("sort", "weight")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].mappingId").isEqualTo("hallucination_rate__hallucination_risk")
                .jsonPath("$.items[0].rawSignals[0].code").isEqualTo("unsupported_claim_count")
                .jsonPath("$.items[0].transformation.label").isEqualTo("Деление")
                .jsonPath("$.selectedChain.scoreImpact.status").isEqualTo("FAIL")
                .jsonPath("$.summary.hardGateMappings").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnFilters() {
        when(signalMetricMappingService.getFilters(eq(null))).thenReturn(Mono.just(SignalMetricMappingResponse.SignalMetricMappingFiltersDto.builder()
                .metricGroups(List.of(SignalMetricMappingResponse.FacetCountDto.builder()
                        .value("quality")
                        .label("Quality")
                        .count(1)
                        .build()))
                .domains(List.of())
                .statuses(List.of())
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/signal-metric-mappings/filters")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.metricGroups[0].value").isEqualTo("quality");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldExplainMappingWithSuppliedValues() {
        when(signalMetricMappingService.explain(eq("hallucination_rate__hallucination_risk"), any(SignalMetricMappingExplainRequest.class)))
                .thenReturn(Mono.just(selectedChain()));

        webTestClient.post()
                .uri("/api/v1/agentops/signal-metric-mappings/{mappingId}/explain", "hallucination_rate__hallucination_risk")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "signalValues", Map.of(
                                "unsupported_claim_count", 7,
                                "answer_claim_count", 23
                        )
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.mappingId").isEqualTo("hallucination_rate__hallucination_risk")
                .jsonPath("$.runExample.value").isEqualTo(0.304348)
                .jsonPath("$.thresholdBands[0].code").isEqualTo("bad");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnNotFoundWhenMappingDetailDoesNotExist() {
        when(signalMetricMappingService.getMappingDetail(eq("missing"), any(), any(), any(), any(), any()))
                .thenReturn(Mono.error(new SignalMetricMappingService.SignalMetricMappingNotFoundException("missing")));

        webTestClient.get()
                .uri("/api/v1/agentops/signal-metric-mappings/{mappingId}", "missing")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error").isEqualTo("signal_metric_mapping_not_found")
                .jsonPath("$.message").isEqualTo("Маппинг сигнала к метрике не найден: missing");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private SignalMetricMappingResponse response() {
        return SignalMetricMappingResponse.builder()
                .items(List.of(SignalMetricMappingResponse.SignalMetricMappingRowDto.builder()
                        .mappingId("hallucination_rate__hallucination_risk")
                        .rawSignals(List.of(SignalMetricMappingResponse.SignalNodeDto.builder()
                                .code("unsupported_claim_count")
                                .displayName("Unsupported Claims")
                                .signalType("raw")
                                .status("active")
                                .build()))
                        .transformation(SignalMetricMappingResponse.TransformationDto.builder()
                                .type("ratio")
                                .label("Деление")
                                .operator("ratio")
                                .inputCodes(List.of("unsupported_claim_count", "answer_claim_count"))
                                .build())
                        .derivedSignal(SignalMetricMappingResponse.SignalNodeDto.builder()
                                .code("hallucination_rate")
                                .displayName("Hallucination Rate")
                                .signalType("derived")
                                .status("active")
                                .build())
                        .formula("unsupported_claim_count / answer_claim_count")
                        .finalMetric(SignalMetricMappingResponse.MetricNodeDto.builder()
                                .code("hallucination_risk")
                                .name("Hallucination Risk")
                                .status("active")
                                .build())
                        .weight(new BigDecimal("0.2500"))
                        .domains(List.of("Safety", "QA"))
                        .hardGateImpact(SignalMetricMappingResponse.HardGateImpactDto.builder()
                                .level("high")
                                .label("Высокое")
                                .hardGate(true)
                                .effect("Может провалить гейт")
                                .build())
                        .status("active")
                        .build()))
                .filters(SignalMetricMappingResponse.SignalMetricMappingFiltersDto.builder()
                        .metricGroups(List.of())
                        .domains(List.of())
                        .statuses(List.of())
                        .build())
                .selectedChain(selectedChain())
                .pageMeta(SignalMetricMappingResponse.PageMetaDto.builder()
                        .offset(5)
                        .limit(25)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .summary(SignalMetricMappingResponse.SummaryDto.builder()
                        .totalMappings(1)
                        .activeMappings(1)
                        .hardGateMappings(1)
                        .totalWeight(new BigDecimal("0.2500"))
                        .build())
                .build();
    }

    private SignalMetricMappingResponse.SelectedSignalMetricChainDto selectedChain() {
        return SignalMetricMappingResponse.SelectedSignalMetricChainDto.builder()
                .mappingId("hallucination_rate__hallucination_risk")
                .chain(List.of())
                .equation("unsupported_claim_count / answer_claim_count")
                .runExample(SignalMetricMappingResponse.RunExampleDto.builder()
                        .parameters(Map.of(
                                "unsupported_claim_count", BigDecimal.valueOf(7),
                                "answer_claim_count", BigDecimal.valueOf(23)
                        ))
                        .value(new BigDecimal("0.304348"))
                        .unit("ratio")
                        .build())
                .thresholdBands(List.of(SignalMetricMappingResponse.ThresholdBandDto.builder()
                        .code("bad")
                        .label("Плохо")
                        .minInclusive(new BigDecimal("0.30"))
                        .level("negative")
                        .scoreImpactPercent(BigDecimal.valueOf(-100))
                        .hardGate(true)
                        .matched(true)
                        .build()))
                .scoreImpact(SignalMetricMappingResponse.ScoreImpactDto.builder()
                        .weight(new BigDecimal("0.2500"))
                        .normalizedScore(BigDecimal.ZERO)
                        .contribution(BigDecimal.ZERO)
                        .maxContribution(new BigDecimal("0.2500"))
                        .contributionLoss(new BigDecimal("0.2500"))
                        .impactDelta(new BigDecimal("-0.2500"))
                        .status("FAIL")
                        .build())
                .meaning("Значение попало в критический диапазон.")
                .recommendations(List.of("Проверить grounding."))
                .build();
    }
}
