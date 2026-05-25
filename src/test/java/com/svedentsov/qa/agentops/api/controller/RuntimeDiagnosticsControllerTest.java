package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RuntimeDiagnosticsRequest;
import com.svedentsov.qa.agentops.api.dto.response.RuntimeDiagnosticsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RuntimeDiagnosticsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.FluxExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuntimeDiagnosticsControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RuntimeDiagnosticsService diagnosticsService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new RuntimeDiagnosticsController(diagnosticsService, permissionService))
                .build();
    }

    @Test
    void shouldReturnRuntimeDiagnostics() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID baselineRunId = UUID.randomUUID();
        when(diagnosticsService.getRuntimeDiagnostics(eq(runId), any(RuntimeDiagnosticsRequest.class)))
                .thenReturn(Mono.just(response(runId, baselineRunId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/runtime-diagnostics")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("baselineRunId", baselineRunId)
                        .queryParam("eventStatus", "ERROR")
                        .queryParam("search", "tool")
                        .queryParam("page", 1)
                        .queryParam("size", 25)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.breadcrumbs[0].label").isEqualTo("Тестирование AI-агентов")
                .jsonPath("$.events.pagination.totalElements").isEqualTo(1)
                .jsonPath("$.rightRail.finalVerdict.label").isEqualTo("УСПЕШНО")
                .jsonPath("$.actions.primary[0].key").isEqualTo("openRunInspector");

        ArgumentCaptor<RuntimeDiagnosticsRequest> requestCaptor = ArgumentCaptor.forClass(RuntimeDiagnosticsRequest.class);
        verify(permissionService).require("AGENTOPS_VIEW");
        verify(diagnosticsService).getRuntimeDiagnostics(eq(runId), requestCaptor.capture());
        RuntimeDiagnosticsRequest request = requestCaptor.getValue();
        assertEquals(modelVersionId, request.modelVersionId());
        assertEquals(projectId, request.projectId());
        assertEquals(baselineRunId, request.baselineRunId());
        assertEquals("ERROR", request.eventStatus());
        assertEquals("tool", request.search());
        assertEquals(1, request.page());
        assertEquals(25, request.size());
    }

    @Test
    void shouldReturnBadRequestForInvalidDiagnosticsQuery() {
        UUID runId = UUID.randomUUID();
        when(diagnosticsService.getRuntimeDiagnostics(eq(runId), any(RuntimeDiagnosticsRequest.class)))
                .thenReturn(Mono.error(new IllegalArgumentException("runId обязателен")));

        webTestClient.get()
                .uri("/api/v1/agentops/runs/{runId}/runtime-diagnostics", runId)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldStreamRuntimeDiagnosticsUntilTerminalSnapshot() {
        UUID runId = UUID.randomUUID();
        UUID baselineRunId = UUID.randomUUID();
        when(diagnosticsService.getRuntimeDiagnostics(eq(runId), any(RuntimeDiagnosticsRequest.class)))
                .thenReturn(Mono.just(response(runId, baselineRunId)));

        FluxExchangeResult<RuntimeDiagnosticsResponse> result = webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/runtime-diagnostics/stream")
                        .queryParam("baselineRunId", baselineRunId)
                        .queryParam("eventStatus", "ERROR")
                        .build(runId))
                .accept(MediaType.TEXT_EVENT_STREAM)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .returnResult(RuntimeDiagnosticsResponse.class);

        StepVerifier.create(result.getResponseBody())
                .assertNext(response -> {
                    assertEquals(runId, response.header().runId());
                    assertEquals(baselineRunId, response.header().baselineRunId());
                    assertEquals(true, response.pageState().terminal());
                })
                .verifyComplete();

        ArgumentCaptor<RuntimeDiagnosticsRequest> requestCaptor = ArgumentCaptor.forClass(RuntimeDiagnosticsRequest.class);
        verify(permissionService).require("AGENTOPS_VIEW");
        verify(diagnosticsService).getRuntimeDiagnostics(eq(runId), requestCaptor.capture());
        RuntimeDiagnosticsRequest request = requestCaptor.getValue();
        assertEquals(baselineRunId, request.baselineRunId());
        assertEquals("ERROR", request.eventStatus());
    }

    private RuntimeDiagnosticsResponse response(UUID runId, UUID baselineRunId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        RuntimeDiagnosticsResponse.ActionDto inspectorAction = RuntimeDiagnosticsResponse.ActionDto.builder()
                .key("openRunInspector")
                .label("Открыть инспектор запуска")
                .icon("ExternalLink")
                .path("/agentops/run-inspector?runId=" + runId)
                .enabled(true)
                .tone("primary")
                .build();
        return RuntimeDiagnosticsResponse.builder()
                .header(RuntimeDiagnosticsResponse.HeaderDto.builder()
                        .runId(runId)
                        .runDisplayName("Запуск #" + runId.toString().substring(0, 8))
                        .status("completed")
                        .statusLabel("Завершен")
                        .verdict("pass")
                        .verdictLabel("УСПЕШНО")
                        .startedAt(now.minusMinutes(2))
                        .finishedAt(now)
                        .durationMs(120000L)
                        .durationText("02:00.000")
                        .baselineRunId(baselineRunId)
                        .live(false)
                        .build())
                .breadcrumbs(List.of(RuntimeDiagnosticsResponse.BreadcrumbDto.builder()
                        .label("Тестирование AI-агентов")
                        .path("/ai-agent-testing")
                        .current(false)
                        .build()))
                .tabs(List.of())
                .planFact(RuntimeDiagnosticsResponse.PlanFactDto.builder().steps(List.of()).legend(List.of()).build())
                .kpis(RuntimeDiagnosticsResponse.KpiGridDto.builder().cards(List.of()).columnsDesktop(4).columnsTablet(3).columnsMobile(1).build())
                .events(RuntimeDiagnosticsResponse.EventPageDto.builder()
                        .rows(List.of())
                        .filters(RuntimeDiagnosticsResponse.EventFiltersDto.builder().sources(List.of()).eventTypes(List.of()).statuses(List.of()).build())
                        .pagination(RuntimeDiagnosticsResponse.PaginationDto.builder()
                                .page(0)
                                .size(50)
                                .totalElements(1)
                                .totalPages(1)
                                .first(true)
                                .last(true)
                                .build())
                        .columns(List.of())
                        .lastUpdatedAt(now)
                        .build())
                .qualityGate(RuntimeDiagnosticsResponse.QualityGateDto.builder()
                        .status("pass")
                        .statusLabel("Завершен")
                        .score(BigDecimal.valueOf(92.4))
                        .threshold(BigDecimal.valueOf(80))
                        .rulesPassed(12)
                        .rulesTotal(14)
                        .triggeredRules(List.of())
                        .build())
                .verdictExplanation(RuntimeDiagnosticsResponse.VerdictExplanationDto.builder()
                        .verdict("pass")
                        .verdictLabel("УСПЕШНО")
                        .tone("success")
                        .summary("Run завершен успешно.")
                        .factors(List.of())
                        .recommendations(List.of())
                        .build())
                .diagnosticsSummary(RuntimeDiagnosticsResponse.DiagnosticsSummaryDto.builder().items(List.of()).warnings(List.of()).build())
                .charts(RuntimeDiagnosticsResponse.ChartsDto.builder().build())
                .rightRail(RuntimeDiagnosticsResponse.RightRailDto.builder()
                        .finalVerdict(RuntimeDiagnosticsResponse.FinalVerdictDto.builder()
                                .verdict("pass")
                                .label("УСПЕШНО")
                                .tone("success")
                                .summary("Run завершен успешно.")
                                .successful(true)
                                .build())
                        .qualityScore(RuntimeDiagnosticsResponse.QualityScoreDto.builder()
                                .value(BigDecimal.valueOf(92.4))
                                .maxValue(BigDecimal.valueOf(100))
                                .threshold(BigDecimal.valueOf(80))
                                .tone("success")
                                .label("92.4 / 100")
                                .build())
                        .triggeredRules(List.of())
                        .diagnosticsSummary(RuntimeDiagnosticsResponse.DiagnosticsSummaryDto.builder().items(List.of()).warnings(List.of()).build())
                        .primaryActions(List.of(inspectorAction))
                        .build())
                .actions(RuntimeDiagnosticsResponse.ActionsDto.builder()
                        .primary(List.of(inspectorAction))
                        .secondary(List.of())
                        .build())
                .pageState(RuntimeDiagnosticsResponse.PageStateDto.builder()
                        .generatedAt(now)
                        .terminal(true)
                        .streamRecommended(false)
                        .status("ready")
                        .warnings(List.of())
                        .build())
                .build();
    }
}
