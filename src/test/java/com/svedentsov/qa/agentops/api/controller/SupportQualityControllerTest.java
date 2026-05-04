package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SupportQualityPageResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SupportQualityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportQualityControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private SupportQualityService supportQualityService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new SupportQualityController(supportQualityService, permissionService)).build();
    }

    @Test
    void shouldReturnSupportQualityPage() {
        UUID modelVersionId = UUID.randomUUID();
        when(supportQualityService.getPage(any(), eq("refund"), any(), eq("prod"), any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(page(modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/support-quality")
                        .queryParam("packageCode", "refund")
                        .queryParam("environment", "prod")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.activePackageCode").isEqualTo("refund")
                .jsonPath("$.metrics[0].metricCode").isEqualTo("accuracy");
    }

    @Test
    void shouldStartEvaluationRun() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        when(supportQualityService.startRun(any())).thenReturn(Mono.just(SupportQualityRunStartResponse.builder()
                .runId(runId)
                .status("completed")
                .scorecardId(scorecardId)
                .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-runs")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"packageCode":"refund","environment":"prod","agentName":"SupportAgent v2.3"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.status").isEqualTo("completed")
                .jsonPath("$.scorecardId").isEqualTo(scorecardId.toString());

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldRejectEvaluationRunWhenPermissionDenied() {
        when(permissionService.require("AGENTOPS_MODEL_EDIT"))
                .thenReturn(Mono.error(new RuntimeException("forbidden")));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-runs")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"packageCode":"refund","environment":"prod","agentName":"SupportAgent v2.3"}
                        """)
                .exchange()
                .expectStatus().is5xxServerError();

        verify(supportQualityService, never()).startRun(any());
    }

    @Test
    void shouldReturnRunPreview() {
        UUID runId = UUID.randomUUID();
        when(supportQualityService.getRunPreview(runId)).thenReturn(Mono.just(SupportQualityPageResponse.RunPreviewDto.builder()
                .runId(runId)
                .status("completed")
                .scenarioPackage("Refund")
                .scenarioName("Refund - item not as described")
                .score(java.math.BigDecimal.valueOf(86))
                .verdict("PASS")
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-runs/{runId}/preview", runId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.scenarioPackage").isEqualTo("Refund")
                .jsonPath("$.score").isEqualTo(86);
    }

    @Test
    void shouldReturnRunDialog() {
        UUID runId = UUID.randomUUID();
        when(supportQualityService.getDialog(runId)).thenReturn(Mono.just(SupportQualityPageResponse.DialogPayloadDto.builder()
                .runId(runId)
                .dialogRef("/api/v1/agentops/evaluation-runs/" + runId + "/dialog")
                .messages(List.of(Map.of("role", "user", "text", "Need refund")))
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-runs/{runId}/dialog", runId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.messages[0].role").isEqualTo("user");
    }

    @Test
    void shouldReturnRunLog() {
        UUID runId = UUID.randomUUID();
        when(supportQualityService.getLog(runId)).thenReturn(Mono.just(SupportQualityPageResponse.LogPayloadDto.builder()
                .runId(runId)
                .logRef("/api/v1/agentops/evaluation-runs/" + runId + "/log")
                .events(List.of(Map.of("type", "run.completed", "status", "completed")))
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-runs/{runId}/log", runId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.events[0].type").isEqualTo("run.completed");
    }

    private SupportQualityPageResponse page(UUID modelVersionId) {
        return SupportQualityPageResponse.builder()
                .headerMeta(SupportQualityPageResponse.HeaderMetaDto.builder()
                        .modelVersionId(modelVersionId)
                        .environment("prod")
                        .generatedAt(OffsetDateTime.now())
                        .dataFreshness("catalog")
                        .build())
                .activePackageCode("refund")
                .scenarioPackages(List.of(SupportQualityPageResponse.ScenarioPackageDto.builder()
                        .id(UUID.randomUUID())
                        .code("refund")
                        .name("Refund")
                        .scenarioCount(2)
                        .active(true)
                        .build()))
                .metrics(List.of(SupportQualityPageResponse.MetricTableRowDto.builder()
                        .index(1)
                        .metricCode("accuracy")
                        .metricName("Accuracy")
                        .groupCode("quality")
                        .weightPercent(java.math.BigDecimal.valueOf(6.154))
                        .hardGate(false)
                        .build()))
                .recommendations(List.of())
                .build();
    }
}
