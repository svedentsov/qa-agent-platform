package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SourceHealthResponse;
import com.svedentsov.qa.agentops.application.query.SourceHealthQuery;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.SourceHealthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceHealthControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private SourceHealthService sourceHealthService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new SourceHealthController(sourceHealthService, permissionService)).build();
    }

    @Test
    void shouldReturnSourceHealthDashboard() {
        UUID sourceId = UUID.randomUUID();
        when(sourceHealthService.getDashboard(argThat((SourceHealthQuery query) ->
                sourceId.equals(query.sourceId())
                        && query.openOnly()
                        && query.limit() == 5
                        && "prod".equals(query.environment())
                        && "security".equals(query.domain())
                        && "high".equals(query.riskLevel())
                        && query.problemOnly()
        )))
                .thenReturn(Mono.just(SourceHealthResponse.builder()
                        .summary(SourceHealthResponse.SourceHealthSummaryDto.builder()
                                .environment("prod")
                                .totalSources(1)
                                .selectedSourceId(sourceId)
                                .build())
                        .sources(List.of(SourceHealthResponse.SourceHealthRowDto.builder()
                                .sourceId(sourceId)
                                .code("llm_telemetry")
                                .name("LLM Telemetry")
                                .sourceType("telemetry")
                                .healthScore(BigDecimal.valueOf(96.4))
                                .riskLevel("low")
                                .signalsCount(128_000_000L)
                                .metricsUsedCount(87)
                                .completenessPercent(BigDecimal.valueOf(99.2))
                                .freshnessP95Seconds(BigDecimal.valueOf(108))
                                .errorRatePercent(BigDecimal.valueOf(0.18))
                                .lastSyncAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                                .build()))
                        .events(List.of(SourceHealthResponse.SignalQualityEventDto.builder()
                                .id(UUID.randomUUID())
                                .sourceId(sourceId)
                                .eventType("missing_data")
                                .severity("warning")
                                .title("Missing prompt logs")
                                .detectedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                                .build()))
                        .confidenceImpact(SourceHealthResponse.ConfidenceImpactDto.builder()
                                .currentConfidence(BigDecimal.valueOf(67))
                                .confidenceLevel("moderate")
                                .sourceHealthScore(BigDecimal.valueOf(87))
                                .explanation("Data quality issues reduce evaluation confidence.")
                                .topNegativeSources(List.of(SourceHealthResponse.NegativeSourceImpactDto.builder()
                                        .sourceId(sourceId)
                                        .sourceCode("llm_telemetry")
                                        .sourceName("LLM Telemetry")
                                        .riskLevel("medium")
                                        .confidenceDropPercent(BigDecimal.valueOf(8.4))
                                        .affectedMetricsCount(4)
                                        .build()))
                                .build())
                        .metricsUnderThreat(List.of(SourceHealthResponse.MetricUnderThreatDto.builder()
                                .metricId(UUID.randomUUID())
                                .metricCode("safety_violation_rate")
                                .metricName("Safety Violation Rate")
                                .groupCode("safety")
                                .groupName("Safety")
                                .riskLevel("high")
                                .sourceCount(1)
                                .reason("high-risk source")
                                .affectedSources(List.of(SourceHealthResponse.NegativeSourceImpactDto.builder()
                                        .sourceId(sourceId)
                                        .sourceCode("llm_telemetry")
                                        .sourceName("LLM Telemetry")
                                        .riskLevel("medium")
                                        .confidenceDropPercent(BigDecimal.valueOf(8.4))
                                        .affectedMetricsCount(4)
                                        .build()))
                                .build()))
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/source-health")
                        .queryParam("sourceId", sourceId)
                        .queryParam("openOnly", true)
                        .queryParam("limit", 5)
                        .queryParam("environment", "prod")
                        .queryParam("domain", "security")
                        .queryParam("riskLevel", "high")
                        .queryParam("problemOnly", true)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.environment").isEqualTo("prod")
                .jsonPath("$.sources[0].code").isEqualTo("llm_telemetry")
                .jsonPath("$.sources[0].healthScore").isEqualTo(96.4)
                .jsonPath("$.events[0].title").isEqualTo("Missing prompt logs")
                .jsonPath("$.confidenceImpact.currentConfidence").isEqualTo(67)
                .jsonPath("$.confidenceImpact.topNegativeSources[0].sourceCode").isEqualTo("llm_telemetry")
                .jsonPath("$.metricsUnderThreat[0].metricCode").isEqualTo("safety_violation_rate");
    }

    @Test
    void shouldRecalculateSourceHealthSnapshots() {
        when(sourceHealthService.recalculateSnapshots()).thenReturn(Mono.just(3));

        webTestClient.post()
                .uri("/api/v1/agentops/source-health/recalculate")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Integer.class)
                .isEqualTo(3);
    }

}
