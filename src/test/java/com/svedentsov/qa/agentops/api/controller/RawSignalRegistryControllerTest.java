package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RawSignalRegistryService;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RawSignalRegistryControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RawSignalRegistryService rawSignalRegistryService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new RawSignalRegistryController(rawSignalRegistryService, permissionService))
                .build();
    }

    @Test
    void shouldSearchRawSignals() {
        UUID signalId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        when(rawSignalRegistryService.searchSignals(
                eq("prompt"),
                eq(sourceId),
                eq("tokens"),
                eq("GenAI"),
                eq("excellent"),
                eq(true),
                eq(true),
                eq(0),
                eq(50),
                eq("code")
        )).thenReturn(Mono.just(RawSignalRegistryResponse.builder()
                .items(List.of(RawSignalRegistryResponse.RawSignalSummaryDto.builder()
                        .id(signalId)
                        .code("prompt_tokens")
                        .displayName("Prompt Tokens")
                        .category("tokens")
                        .dataType("integer")
                        .unit("tokens")
                        .frequency("per_run")
                        .required(true)
                        .usedInMetricsCount(2)
                        .derivedSignalCount(2)
                        .domains(List.of("GenAI", "Cost"))
                        .quality(RawSignalRegistryResponse.QualitySummaryDto.builder()
                                .status("excellent")
                                .label("Отлично")
                                .missingRate(BigDecimal.valueOf(0.0002))
                                .build())
                        .build()))
                .sources(List.of())
                .facets(RawSignalRegistryResponse.FacetsDto.builder().build())
                .pageMeta(RawSignalRegistryResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(50)
                        .returned(1)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/raw-signals")
                        .queryParam("query", "prompt")
                        .queryParam("sourceId", sourceId)
                        .queryParam("category", "tokens")
                        .queryParam("domain", "GenAI")
                        .queryParam("qualityStatus", "excellent")
                        .queryParam("required", true)
                        .queryParam("usedInMetrics", true)
                        .queryParam("offset", 0)
                        .queryParam("limit", 50)
                        .queryParam("sort", "code")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].code").isEqualTo("prompt_tokens")
                .jsonPath("$.items[0].quality.label").isEqualTo("Отлично")
                .jsonPath("$.pageMeta.total").isEqualTo(1);
    }

    @Test
    void shouldReturnRawSignalDetail() {
        UUID signalId = UUID.randomUUID();
        when(rawSignalRegistryService.getSignalDetail(signalId))
                .thenReturn(Mono.just(RawSignalRegistryResponse.RawSignalDetailResponse.builder()
                        .signal(RawSignalRegistryResponse.RawSignalSummaryDto.builder()
                                .id(signalId)
                                .code("timeout_count")
                                .displayName("Timeout Count")
                                .category("tooling")
                                .dataType("integer")
                                .frequency("per_run")
                                .quality(RawSignalRegistryResponse.QualitySummaryDto.builder()
                                        .status("attention")
                                        .label("Требует внимания")
                                        .build())
                                .build())
                        .metrics(List.of())
                        .sampleValues(List.of())
                        .warnings(List.of())
                        .events(List.of())
                        .derivedSignals(List.of())
                        .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/raw-signals/{signalId}", signalId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.signal.code").isEqualTo("timeout_count")
                .jsonPath("$.signal.quality.label").isEqualTo("Требует внимания");
    }

    @Test
    void shouldReturnRawSignalFilters() {
        when(rawSignalRegistryService.getFilters())
                .thenReturn(Mono.just(RawSignalRegistryResponse.RawSignalFiltersResponse.builder()
                        .sources(List.of())
                        .facets(RawSignalRegistryResponse.FacetsDto.builder().build())
                        .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/raw-signals/filters")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.sources").isArray();
    }
}
