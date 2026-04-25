package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.SourceHealthResponse;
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
import static org.mockito.ArgumentMatchers.eq;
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
        when(sourceHealthService.getDashboard(eq(sourceId), eq(true), eq(5)))
                .thenReturn(Mono.just(SourceHealthResponse.builder()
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
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/source-health")
                        .queryParam("sourceId", sourceId)
                        .queryParam("openOnly", true)
                        .queryParam("limit", 5)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.sources[0].code").isEqualTo("llm_telemetry")
                .jsonPath("$.sources[0].healthScore").isEqualTo(96.4)
                .jsonPath("$.events[0].title").isEqualTo("Missing prompt logs");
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
