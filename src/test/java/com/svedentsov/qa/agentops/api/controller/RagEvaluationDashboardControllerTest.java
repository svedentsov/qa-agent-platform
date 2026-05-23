package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RagEvaluationDashboardRequest;
import com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RagEvaluationDashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagEvaluationDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RagEvaluationDashboardService service;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new RagEvaluationDashboardController(service, permissionService))
                .build();
    }

    @Test
    void shouldReturnDashboardAndCheckPermission() {
        RagEvaluationDashboardRequest expectedRequest = new RagEvaluationDashboardRequest(
                null,
                "RAG QA Agent",
                null,
                "stage",
                "faq",
                "mortgage",
                Instant.parse("2026-05-12T00:00:00Z"),
                Instant.parse("2026-05-18T23:59:59Z"),
                null,
                null,
                null,
                "unsupported_claim_rate",
                null
        );
        when(service.getDashboard(eq(expectedRequest))).thenReturn(Mono.just(response()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/rag-evaluation")
                        .queryParam("agentName", "RAG QA Agent")
                        .queryParam("environment", "stage")
                        .queryParam("scenarioPackageCode", "faq")
                        .queryParam("segment", "mortgage")
                        .queryParam("start", "2026-05-12T00:00:00Z")
                        .queryParam("end", "2026-05-18T23:59:59Z")
                        .queryParam("selectedMetricCode", "unsupported_claim_rate")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.title").isEqualTo("RAG Оценка")
                .jsonPath("$.pageMeta.hasSampleRun").isEqualTo(false);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(service).getDashboard(eq(expectedRequest));
    }

    @Test
    void shouldReturnBadRequestWhenServiceRejectsInvalidPeriod() {
        when(service.getDashboard(any())).thenReturn(Mono.error(new IllegalArgumentException("invalid period")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/rag-evaluation")
                        .queryParam("start", "2026-05-18T00:00:00Z")
                        .queryParam("end", "2026-05-12T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isBadRequest();

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private RagEvaluationDashboardResponse response() {
        return RagEvaluationDashboardResponse.builder()
                .header(RagEvaluationDashboardResponse.RagEvaluationHeaderDto.builder()
                        .title("RAG Оценка")
                        .build())
                .filters(RagEvaluationDashboardResponse.RagEvaluationFiltersDto.builder()
                        .agents(List.of())
                        .versions(List.of())
                        .scenarioPackages(List.of())
                        .segments(List.of())
                        .environments(List.of())
                        .selected(RagEvaluationDashboardResponse.RagSelectedFiltersDto.builder().build())
                        .build())
                .scenarioPackages(List.of())
                .metrics(RagEvaluationDashboardResponse.RagMetricTableDto.builder()
                        .groups(List.of())
                        .rows(List.of())
                        .legend(List.of())
                        .build())
                .answerPanel(RagEvaluationDashboardResponse.RagAnswerPanelDto.builder()
                        .tabs(List.of())
                        .citations(List.of())
                        .trace(List.of())
                        .signals(List.of())
                        .build())
                .scoreSummary(RagEvaluationDashboardResponse.RagScoreSummaryDto.builder()
                        .mainReasons(List.of())
                        .build())
                .metricContributions(List.of())
                .checks(List.of())
                .metricDrilldown(RagEvaluationDashboardResponse.RagMetricDrilldownDto.builder()
                        .worstRuns(List.of())
                        .insights(List.of())
                        .build())
                .versionComparison(List.of())
                .pageMeta(RagEvaluationDashboardResponse.RagEvaluationPageMetaDto.builder()
                        .hasBaseline(false)
                        .hasSampleRun(false)
                        .partialData(false)
                        .warnings(List.of())
                        .emptyReasons(List.of())
                        .build())
                .build();
    }
}
