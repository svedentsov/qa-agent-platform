package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.SignalStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RawSignalRegistryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalRegistryControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RawSignalRegistryService signalRegistryService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new SignalRegistryController(signalRegistryService, permissionService))
                .build();
    }

    @Test
    void shouldSearchSignalsWithExtendedFilters() {
        UUID signalId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        when(signalRegistryService.searchSignals(
                eq("prompt"),
                eq("raw"),
                eq(sourceId),
                eq("tokens"),
                eq("GenAI"),
                eq("good"),
                eq("active"),
                eq(true),
                eq(true),
                eq(false),
                eq(5),
                eq(25),
                eq("quality")
        )).thenReturn(Mono.just(registryResponse(signalId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/signals")
                        .queryParam("query", "prompt")
                        .queryParam("signalType", "raw")
                        .queryParam("sourceId", sourceId)
                        .queryParam("category", "tokens")
                        .queryParam("domain", "GenAI")
                        .queryParam("qualityStatus", "good")
                        .queryParam("status", "active")
                        .queryParam("required", true)
                        .queryParam("usedInMetrics", true)
                        .queryParam("hasWarnings", false)
                        .queryParam("offset", 5)
                        .queryParam("limit", 25)
                        .queryParam("sort", "quality")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].code").isEqualTo("prompt_tokens")
                .jsonPath("$.counts.raw").isEqualTo(1)
                .jsonPath("$.pageMeta.total").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldCreateSignalThroughManagePermission() {
        UUID signalId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        when(signalRegistryService.createSignal(any(SignalUpsertRequest.class)))
                .thenReturn(Mono.just(detailResponse(signalId)));

        webTestClient.post()
                .uri("/api/v1/agentops/signals")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "code", "latency_sec",
                        "displayName", "Latency Seconds",
                        "category", "performance",
                        "signalType", "derived",
                        "sourceId", sourceId,
                        "dataType", "decimal",
                        "frequency", "per_run",
                        "formula", "latency_ms / 1000"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.signal.code").isEqualTo("prompt_tokens");

        verify(permissionService).require("AGENTOPS_MANAGE");
    }

    @Test
    void shouldUpdateSignalStatusThroughManagePermission() {
        UUID signalId = UUID.randomUUID();
        when(signalRegistryService.updateSignalStatus(eq(signalId), any(SignalStatusUpdateRequest.class)))
                .thenReturn(Mono.just(detailResponse(signalId)));

        webTestClient.patch()
                .uri("/api/v1/agentops/signals/{signalId}/status", signalId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("status", "archived", "changedBy", "qa"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.signal.code").isEqualTo("prompt_tokens");

        verify(permissionService).require("AGENTOPS_MANAGE");
    }

    @Test
    void shouldReturnRelatedRunsAndHistory() {
        UUID signalId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID historyId = UUID.randomUUID();
        when(signalRegistryService.getRelatedRuns(signalId, 3))
                .thenReturn(Flux.just(RawSignalRegistryResponse.RelatedRunDto.builder()
                        .runId(runId)
                        .runKey("run_01")
                        .agentName("agent_sales_v2")
                        .status("success")
                        .verdict("PASS")
                        .value(BigDecimal.valueOf(1_245))
                        .startedAt(OffsetDateTime.parse("2026-04-26T10:21:33Z"))
                        .build()));
        when(signalRegistryService.getSignalHistory(signalId, 2))
                .thenReturn(Flux.just(RawSignalRegistryResponse.SignalHistoryEventDto.builder()
                        .id(historyId)
                        .action("status_update")
                        .actor("qa")
                        .details(Map.of("status", "archived"))
                        .createdAt(OffsetDateTime.parse("2026-04-26T11:00:00Z"))
                        .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/signals/{signalId}/runs?limit=3", signalId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].runKey").isEqualTo("run_01")
                .jsonPath("$[0].status").isEqualTo("success");

        webTestClient.get()
                .uri("/api/v1/agentops/signals/{signalId}/history?limit=2", signalId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].action").isEqualTo("status_update")
                .jsonPath("$[0].details.status").isEqualTo("archived");

        verify(permissionService, times(2)).require("AGENTOPS_VIEW");
    }

    private RawSignalRegistryResponse registryResponse(UUID signalId) {
        return RawSignalRegistryResponse.builder()
                .items(List.of(summary(signalId)))
                .sources(List.of())
                .counts(RawSignalRegistryResponse.CountsDto.builder()
                        .all(1)
                        .raw(1)
                        .derived(0)
                        .warning(0)
                        .critical(0)
                        .build())
                .facets(RawSignalRegistryResponse.FacetsDto.builder().build())
                .pageMeta(RawSignalRegistryResponse.PageMetaDto.builder()
                        .offset(5)
                        .limit(25)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build();
    }

    private RawSignalRegistryResponse.RawSignalDetailResponse detailResponse(UUID signalId) {
        return RawSignalRegistryResponse.RawSignalDetailResponse.builder()
                .signal(summary(signalId))
                .metrics(List.of())
                .sampleValues(List.of())
                .warnings(List.of())
                .events(List.of())
                .derivedSignals(List.of())
                .sourceSignals(List.of())
                .relatedRuns(List.of())
                .history(List.of())
                .build();
    }

    private RawSignalRegistryResponse.RawSignalSummaryDto summary(UUID signalId) {
        return RawSignalRegistryResponse.RawSignalSummaryDto.builder()
                .id(signalId)
                .code("prompt_tokens")
                .displayName("Prompt Tokens")
                .category("tokens")
                .signalType("raw")
                .status("active")
                .dataType("integer")
                .unit("tokens")
                .frequency("per_run")
                .required(true)
                .usedInMetricsCount(2)
                .domains(List.of("GenAI", "Cost"))
                .quality(RawSignalRegistryResponse.QualitySummaryDto.builder()
                        .status("good")
                        .label("Good")
                        .missingRate(BigDecimal.valueOf(0.0001))
                        .build())
                .build();
    }
}
