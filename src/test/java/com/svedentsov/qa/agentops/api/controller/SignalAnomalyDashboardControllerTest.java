package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SignalAnomalyDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SignalAnomalyDashboardQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SignalAnomalyDashboardService;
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
class SignalAnomalyDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private SignalAnomalyDashboardService dashboardService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new SignalAnomalyDashboardController(dashboardService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnSignalAnomalyDashboardAndCheckPermission() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        SignalAnomalyDashboardQuery expectedQuery = new SignalAnomalyDashboardQuery(
                projectId,
                modelVersionId,
                Instant.parse("2026-05-06T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                Instant.parse("2026-05-05T00:00:00Z"),
                Instant.parse("2026-05-06T00:00:00Z"),
                null,
                null,
                "Исследовательский агент",
                "L3",
                "продакшен",
                "critical",
                "active",
                "hallucination_rate",
                25,
                7
        );
        when(dashboardService.getDashboard(eq(expectedQuery))).thenReturn(Mono.just(response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/signal-anomalies/dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("start", "2026-05-06T00:00:00Z")
                        .queryParam("end", "2026-05-07T00:00:00Z")
                        .queryParam("compareStart", "2026-05-05T00:00:00Z")
                        .queryParam("compareEnd", "2026-05-06T00:00:00Z")
                        .queryParam("agentName", "Исследовательский агент")
                        .queryParam("agentLevel", "L3")
                        .queryParam("environment", "продакшен")
                        .queryParam("severity", "critical")
                        .queryParam("status", "active")
                        .queryParam("signalCode", "hallucination_rate")
                        .queryParam("limit", 25)
                        .queryParam("relatedRunLimit", 7)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.activeAnomalies").isEqualTo(1)
                .jsonPath("$.signals[0].signalCode").isEqualTo("hallucination_rate")
                .jsonPath("$.anomalies[0].zScore").isEqualTo(3.2)
                .jsonPath("$.selectedSignal.confidenceRecommendation.recommendedConfidence").isEqualTo(74.0);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(dashboardService).getDashboard(eq(expectedQuery));
    }

    @Test
    void shouldReturnSelectedSignalDetails() {
        when(dashboardService.getSignalDetails(any())).thenReturn(Mono.just(selectedSignal()));

        webTestClient.get()
                .uri("/api/v1/agentops/signal-anomalies/hallucination_rate?relatedRunLimit=5")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.signalCode").isEqualTo("hallucination_rate")
                .jsonPath("$.recommendedActions[0].code").isEqualTo("open_run_inspector");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnRelatedRunsForSignalWindow() {
        when(dashboardService.getRelatedRuns(any())).thenReturn(Mono.just(List.of(SignalAnomalyDashboardResponse.RelatedRunDto.builder()
                .agentName("Исследовательский агент")
                .formattedSignalValue("5.6%")
                .anomalyStatus("related")
                .build())));

        webTestClient.get()
                .uri("/api/v1/agentops/signal-anomalies/hallucination_rate/runs?relatedRunLimit=3")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].agentName").isEqualTo("Исследовательский агент")
                .jsonPath("$[0].formattedSignalValue").isEqualTo("5.6%");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private SignalAnomalyDashboardResponse response(UUID projectId, UUID modelVersionId) {
        return SignalAnomalyDashboardResponse.builder()
                .headerMeta(SignalAnomalyDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-05-07T12:00:00Z"))
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(Instant.parse("2026-05-06T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-05-07T00:00:00Z"))
                        .selectedSignalCode("hallucination_rate")
                        .build())
                .summary(SignalAnomalyDashboardResponse.SignalAnomalySummaryDto.builder()
                        .activeAnomalies(1)
                        .criticalSpikes(1)
                        .driftingSignals(0)
                        .brokenSources(0)
                        .confidenceLossPercent(new BigDecimal("18.0"))
                        .status("critical")
                        .statusReasons(List.of("Есть активные аномалии сигналов."))
                        .build())
                .signals(List.of(SignalAnomalyDashboardResponse.SignalCardDto.builder()
                        .signalCode("hallucination_rate")
                        .displayName("Частота галлюцинаций")
                        .currentValue(new BigDecimal("0.056"))
                        .formattedCurrentValue("5.6%")
                        .zScore(new BigDecimal("3.2"))
                        .severity("critical")
                        .status("active")
                        .affectedMetricCodes(List.of("hallucination_risk"))
                        .series(List.of())
                        .anomalyWindows(List.of())
                        .build()))
                .anomalies(List.of(SignalAnomalyDashboardResponse.SignalAnomalyRowDto.builder()
                        .anomalyId("hallucination_rate_1")
                        .signalCode("hallucination_rate")
                        .signalName("Частота галлюцинаций")
                        .observedValue(new BigDecimal("0.056"))
                        .formattedObservedValue("5.6%")
                        .expectedRange("0.8% - 2.5%")
                        .zScore(new BigDecimal("3.2"))
                        .severity("critical")
                        .status("active")
                        .affectedMetrics(List.of())
                        .affectedAgents(List.of("Исследовательский агент"))
                        .build()))
                .selectedSignal(selectedSignal())
                .kpis(List.of())
                .filters(SignalAnomalyDashboardResponse.SignalAnomalyFiltersDto.builder().build())
                .dataQuality(SignalAnomalyDashboardResponse.DataQualityDto.builder().status("ok").build())
                .pageMeta(SignalAnomalyDashboardResponse.PageMetaDto.builder()
                        .limit(25)
                        .returnedAnomalies(1)
                        .totalAnomalies(1)
                        .relatedRunLimit(7)
                        .build())
                .build();
    }

    private SignalAnomalyDashboardResponse.SelectedSignalDto selectedSignal() {
        return SignalAnomalyDashboardResponse.SelectedSignalDto.builder()
                .signalCode("hallucination_rate")
                .displayName("Частота галлюцинаций")
                .overview("Сигнал выше ожидаемого диапазона.")
                .possibleCauses(List.of())
                .relatedRuns(List.of())
                .recommendedActions(List.of(SignalAnomalyDashboardResponse.SignalAnomalyRecommendedActionDto.builder()
                        .code("open_run_inspector")
                        .title("Открыть связанные запуски")
                        .build()))
                .confidenceRecommendation(SignalAnomalyDashboardResponse.SignalConfidenceRecommendationDto.builder()
                        .currentConfidence(new BigDecimal("96.0"))
                        .recommendedConfidence(new BigDecimal("74.0"))
                        .confidenceDelta(new BigDecimal("-22.0"))
                        .appliedSignals(List.of("hallucination_rate"))
                        .build())
                .build();
    }
}
