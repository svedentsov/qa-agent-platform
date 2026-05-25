package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.ScenarioCoverageMatrixService;
import com.svedentsov.qa.agentops.application.service.ScenarioCoverageMatrixSavedViewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScenarioCoverageMatrixControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScenarioCoverageMatrixService matrixService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @Mock
    private ScenarioCoverageMatrixSavedViewService savedViewService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new ScenarioCoverageMatrixController(matrixService, savedViewService, permissionService))
                .build();
    }

    @Test
    void shouldReturnScenarioCoverageMatrix() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        ArgumentCaptor<ScenarioCoverageMatrixQuery> queryCaptor = ArgumentCaptor.forClass(ScenarioCoverageMatrixQuery.class);
        when(matrixService.getMatrix(any())).thenReturn(Mono.just(response(projectId, modelVersionId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-coverage-matrix")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("periodStart", "2026-04-25T00:00:00Z")
                        .queryParam("periodEnd", "2026-05-25T23:59:59Z")
                        .queryParam("environment", "prod")
                        .queryParam("version", "v1")
                        .queryParam("agentLevel", "L4")
                        .queryParam("agentGroup", "Оркестраторы")
                        .queryParam("agentName", "Оркестратор ядра")
                        .queryParam("domain", "RAG")
                        .queryParam("checkType", "functional")
                        .queryParam("tag", "smoke")
                        .queryParam("risk", "critical")
                        .queryParam("grouping", "level_group_agent")
                        .queryParam("problemOnly", "true")
                        .queryParam("selectedCellId", "agent-core:functional")
                        .queryParam("limit", 500)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.title").isEqualTo("Матрица покрытия сценариев")
                .jsonPath("$.summary.totalAgents").isEqualTo(2)
                .jsonPath("$.columns[0].key").isEqualTo("functional")
                .jsonPath("$.rows[0].displayName").isEqualTo("Оркестратор ядра")
                .jsonPath("$.recommendations.missingTests[0].dimensionKey").isEqualTo("security")
                .jsonPath("$.view.problemOnly").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(matrixService).getMatrix(queryCaptor.capture());
        ScenarioCoverageMatrixQuery query = queryCaptor.getValue();
        assertThat(query.projectId()).isEqualTo(projectId);
        assertThat(query.modelVersionId()).isEqualTo(modelVersionId);
        assertThat(query.environment()).isEqualTo("prod");
        assertThat(query.agentName()).isEqualTo("Оркестратор ядра");
        assertThat(query.risk()).isEqualTo("critical");
        assertThat(query.problemOnly()).isTrue();
        assertThat(query.limit()).isEqualTo(500);
    }

    @Test
    void shouldReturnBadRequestOnInvalidQuery() {
        when(matrixService.getMatrix(any())).thenReturn(Mono.error(new IllegalArgumentException("invalid date range")));

        webTestClient.get()
                .uri("/api/v1/agentops/scenario-coverage-matrix?periodStart=2026-05-25T00:00:00Z&periodEnd=2026-04-25T00:00:00Z")
                .exchange()
                .expectStatus().isBadRequest();

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private ScenarioCoverageMatrixResponse response(UUID projectId, UUID modelVersionId) {
        return ScenarioCoverageMatrixResponse.builder()
                .header(ScenarioCoverageMatrixResponse.HeaderDto.builder()
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(OffsetDateTime.parse("2026-04-25T00:00:00Z"))
                        .periodEnd(OffsetDateTime.parse("2026-05-25T23:59:59Z"))
                        .updatedAt(OffsetDateTime.parse("2026-05-25T10:00:00Z"))
                        .environment("prod")
                        .version("v1")
                        .title("Матрица покрытия сценариев")
                        .subtitle("Карта покрытия тестированием по агентам и измерениям")
                        .build())
                .summary(ScenarioCoverageMatrixResponse.SummaryDto.builder()
                        .totalAgents(2)
                        .activeAgents(2)
                        .totalScenarios(18)
                        .uniqueScenarios(16)
                        .staleScenarios(2)
                        .duplicateScenarios(1)
                        .criticalAgents(1)
                        .problemRows(1)
                        .problemCells(1)
                        .averageCoveragePercent(BigDecimal.valueOf(72))
                        .coverageGapPercent(BigDecimal.valueOf(18))
                        .targetCoveragePercent(BigDecimal.valueOf(80))
                        .build())
                .filters(ScenarioCoverageMatrixResponse.FiltersDto.builder()
                        .environments(List.of("prod"))
                        .versions(List.of("v1"))
                        .agentLevels(List.of("L4"))
                        .agentGroups(List.of("Оркестраторы"))
                        .agents(List.of("Оркестратор ядра"))
                        .domains(List.of("RAG"))
                        .checkTypes(List.of("functional"))
                        .tags(List.of("smoke"))
                        .risks(List.of("critical"))
                        .groupings(List.of("level_group_agent"))
                        .build())
                .kpis(List.of(ScenarioCoverageMatrixResponse.KpiDto.builder()
                        .key("averageCoverage")
                        .title("Среднее покрытие")
                        .value("72")
                        .formattedValue("72%")
                        .severity("warning")
                        .meta("Целевое: 80%")
                        .build()))
                .columns(List.of(ScenarioCoverageMatrixResponse.DimensionColumnDto.builder()
                        .key("functional")
                        .label("Функциональные")
                        .description("Успешный путь")
                        .targetCoveragePercent(BigDecimal.valueOf(80))
                        .targetScenarioCount(5)
                        .weight(BigDecimal.ONE)
                        .enabled(true)
                        .build()))
                .rows(List.of(row()))
                .recommendations(ScenarioCoverageMatrixResponse.RecommendationRailDto.builder()
                        .missingTests(List.of(ScenarioCoverageMatrixResponse.RecommendationItemDto.builder()
                                .id("missing-1")
                                .title("Оркестратор ядра - Безопасность")
                                .description("Не хватает сценариев безопасности")
                                .severity("critical")
                                .entityType("agent")
                                .entityId("Оркестратор ядра")
                                .agentName("Оркестратор ядра")
                                .agentLevel("L4")
                                .dimensionKey("security")
                                .coveragePercent(BigDecimal.valueOf(42))
                                .count(3)
                                .actionLabel("Открыть")
                                .targetPath("/ai-agent-testing/scenarios")
                                .build()))
                        .weakDomains(List.of())
                        .duplicateScenarios(List.of())
                        .highRiskAgents(List.of())
                        .updatedAt(OffsetDateTime.parse("2026-05-25T10:00:00Z"))
                        .build())
                .insights(ScenarioCoverageMatrixResponse.BottomInsightsDto.builder()
                        .coverageTrend(List.of(ScenarioCoverageMatrixResponse.TrendPointDto.builder()
                                .date(LocalDate.parse("2026-05-25"))
                                .averageCoveragePercent(BigDecimal.valueOf(72))
                                .targetCoveragePercent(BigDecimal.valueOf(80))
                                .gapPercent(BigDecimal.valueOf(8))
                                .build()))
                        .riskDistribution(List.of())
                        .levelCoverage(List.of())
                        .runActivity(List.of())
                        .environmentStatuses(List.of())
                        .freshnessBuckets(List.of())
                        .build())
                .view(ScenarioCoverageMatrixResponse.MatrixViewDto.builder()
                        .grouping("level_group_agent")
                        .problemOnly(true)
                        .visibleDimensions(List.of("functional"))
                        .density("comfortable")
                        .build())
                .build();
    }

    private ScenarioCoverageMatrixResponse.AgentCoverageRowDto row() {
        return ScenarioCoverageMatrixResponse.AgentCoverageRowDto.builder()
                .rowId("agent-core-orchestrator")
                .rowType("agent")
                .name("Оркестратор ядра")
                .displayName("Оркестратор ядра")
                .agentLevel("L4")
                .groupName("Оркестраторы")
                .depth(1)
                .childCount(0)
                .active(true)
                .problem(true)
                .riskLevel("critical")
                .totalScenarios(5)
                .cells(List.of(ScenarioCoverageMatrixResponse.CoverageCellDto.builder()
                        .cellId("agent-core:functional")
                        .rowId("agent-core-orchestrator")
                        .dimensionKey("functional")
                        .coveragePercent(BigDecimal.valueOf(72))
                        .status("partial")
                        .riskLevel("medium")
                        .scenarioCount(4)
                        .targetScenarioCount(5)
                        .freshScenarioCount(3)
                        .staleScenarioCount(1)
                        .passedScenarioCount(3)
                        .failedScenarioCount(1)
                        .duplicateScenarioCount(0)
                        .lastRunAt(OffsetDateTime.parse("2026-05-25T09:00:00Z"))
                        .gapPercentPoints(BigDecimal.valueOf(8))
                        .build()))
                .totalCoverage(ScenarioCoverageMatrixResponse.TotalCoverageDto.builder()
                        .coveragePercent(BigDecimal.valueOf(57))
                        .status("fail")
                        .riskLevel("critical")
                        .scenarioCount(5)
                        .targetScenarioCount(9)
                        .staleScenarioCount(1)
                        .failedScenarioCount(2)
                        .duplicateScenarioCount(0)
                        .build())
                .build();
    }
}

