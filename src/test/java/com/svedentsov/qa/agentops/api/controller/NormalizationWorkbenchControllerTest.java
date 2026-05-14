package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.NormalizationWorkbenchService;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NormalizationWorkbenchControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private NormalizationWorkbenchService workbenchService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        this.webTestClient = WebTestClient
                .bindToController(new NormalizationWorkbenchController(workbenchService, permissionService))
                .build();
    }

    @Test
    void shouldReturnWorkbenchPayload() {
        UUID versionId = UUID.randomUUID();
        NormalizationWorkbenchResponse response = NormalizationWorkbenchResponse.builder()
                .modelId(UUID.randomUUID())
                .modelName("Оценка AgentOps")
                .modelVersionId(versionId)
                .modelVersion("1.0.0")
                .versionStatus("draft")
                .versions(List.of())
                .rows(List.of(NormalizationWorkbenchResponse.MetricRowDto.builder()
                        .index(1)
                        .metricCode("accuracy")
                        .metricName("Точность")
                        .clampEnabled(true)
                        .invertEnabled(false)
                        .hardGate(false)
                        .included(true)
                        .sortOrder(1)
                        .build()))
                .distributions(List.of())
                .summary(NormalizationWorkbenchResponse.WorkbenchSummaryDto.builder()
                        .metricCount(1)
                        .normalizedMetricCount(1)
                        .hardGateCount(0)
                        .hasDistributionData(false)
                        .build())
                .build();
        when(workbenchService.getWorkbench(eq(versionId), isNull(), eq(14))).thenReturn(Mono.just(response));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/normalization/workbench")
                        .queryParam("modelVersionId", versionId)
                        .queryParam("distributionDays", 14)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.modelVersion").isEqualTo("1.0.0")
                .jsonPath("$.rows[0].metricCode").isEqualTo("accuracy")
                .jsonPath("$.summary.metricCount").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnSimulationPayload() {
        UUID versionId = UUID.randomUUID();
        NormalizationWorkbenchSimulationResponse response = NormalizationWorkbenchSimulationResponse.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(84.25))
                .totalScoreRatio(BigDecimal.valueOf(0.8425))
                .verdict("pass")
                .metrics(Map.of("accuracy", NormalizationWorkbenchSimulationResponse.MetricSimulationDto.builder()
                        .metricCode("accuracy")
                        .metricName("Точность")
                        .rawValue(BigDecimal.valueOf(0.91))
                        .normalizedScore(BigDecimal.valueOf(91))
                        .normalizedScoreRatio(BigDecimal.valueOf(0.91))
                        .weightPercent(BigDecimal.valueOf(100))
                        .contribution(BigDecimal.valueOf(91))
                        .status("pass")
                        .hardGate(false)
                        .build()))
                .hardGateResults(List.of())
                .build();
        when(workbenchService.simulate(any())).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/normalization/workbench/simulate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "modelVersionId": "%s",
                          "metricValues": {
                            "accuracy": 0.91
                          },
                          "createdBy": "controller-test"
                        }
                        """.formatted(versionId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.totalScore").isEqualTo(84.25)
                .jsonPath("$.metrics.accuracy.normalizedScore").isEqualTo(91)
                .jsonPath("$.verdict").isEqualTo("pass");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldSaveNormalizationWorkbenchPayload() {
        UUID sourceVersionId = UUID.randomUUID();
        UUID savedVersionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        NormalizationWorkbenchResponse response = NormalizationWorkbenchResponse.builder()
                .modelId(UUID.randomUUID())
                .modelName("Оценка AgentOps")
                .modelVersionId(savedVersionId)
                .modelVersion("1.0.0-draft")
                .versionStatus("draft")
                .versions(List.of())
                .rows(List.of())
                .distributions(List.of())
                .build();
        when(workbenchService.save(any())).thenReturn(Mono.just(response));

        webTestClient.put()
                .uri("/api/v1/agentops/normalization/workbench")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "modelVersionId": "%s",
                          "updatedBy": "controller-test",
                          "rules": [
                            {
                              "ruleId": "%s",
                              "targetValue": 0.95,
                              "weightPercent": 75,
                              "normalizationOverride": "log"
                            }
                          ]
                        }
                        """.formatted(sourceVersionId, ruleId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(savedVersionId.toString())
                .jsonPath("$.versionStatus").isEqualTo("draft");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(workbenchService).save(any());
    }

    @Test
    void shouldReturnBadRequestWhenWorkbenchRequestIsInvalid() {
        when(workbenchService.getWorkbench(isNull(), isNull(), eq(30)))
                .thenReturn(Mono.error(new IllegalArgumentException("Опубликованная модель не найдена")));

        webTestClient.get()
                .uri("/api/v1/agentops/normalization/workbench")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnBadRequestWhenSimulationRequestIsInvalid() {
        when(workbenchService.simulate(any()))
                .thenReturn(Mono.error(new IllegalArgumentException("modelVersionId обязателен")));

        webTestClient.post()
                .uri("/api/v1/agentops/normalization/workbench/simulate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"metricValues\":{}}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnBadRequestWhenSaveRequestIsInvalid() {
        when(workbenchService.save(any()))
                .thenReturn(Mono.error(new IllegalArgumentException("modelVersionId обязателен")));

        webTestClient.put()
                .uri("/api/v1/agentops/normalization/workbench")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"rules\":[]}")
                .exchange()
                .expectStatus().isBadRequest();
    }
}
