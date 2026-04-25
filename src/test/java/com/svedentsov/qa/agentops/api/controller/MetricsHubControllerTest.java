package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.MetricsHubResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricsHubService;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricsHubControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricsHubService metricsHubService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new MetricsHubController(metricsHubService, permissionService)).build();
    }

    @Test
    void shouldReturnMetricsHub() {
        UUID versionId = UUID.randomUUID();
        when(metricsHubService.getMetricsHub(eq(versionId), any(), eq("support-agent"), any(), any(), any(), any(), any(), eq(true)))
                .thenReturn(Mono.just(response(versionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metrics-hub")
                        .queryParam("modelVersionId", versionId)
                        .queryParam("agentName", "support-agent")
                        .queryParam("start", "2026-04-24T00:00:00Z")
                        .queryParam("end", "2026-04-24T23:59:59Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.scoreSummary.totalScore").isEqualTo(82.4)
                .jsonPath("$.metrics[0].metricCode").isEqualTo("accuracy");
    }

    private MetricsHubResponse response(UUID versionId) {
        return MetricsHubResponse.builder()
                .headerMeta(MetricsHubResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-24T10:00:00Z"))
                        .modelVersionId(versionId)
                        .dataFreshness("scorecard")
                        .build())
                .scoreSummary(MetricsHubResponse.ScoreSummaryDto.builder()
                        .totalScore(BigDecimal.valueOf(82.4))
                        .verdict("WARN")
                        .persistedScorecard(true)
                        .build())
                .metrics(List.of(MetricsHubResponse.MetricScoreRowDto.builder()
                        .metricCode("accuracy")
                        .metricName("Accuracy")
                        .groupCode("quality")
                        .groupName("Quality")
                        .normalizedScore(BigDecimal.valueOf(82.4))
                        .weightPercent(BigDecimal.valueOf(20))
                        .contribution(BigDecimal.valueOf(16.48))
                        .status("PASS")
                        .hardGate(false)
                        .build()))
                .hardGateResults(List.of())
                .topContributors(List.of())
                .recommendations(List.of())
                .build();
    }
}
