package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageBulkActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.ScenarioLibraryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScenarioLibraryControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScenarioLibraryService scenarioLibraryService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new ScenarioLibraryController(scenarioLibraryService, permissionService))
                .build();
    }

    @Test
    void shouldReturnScenarioLibraryPage() {
        UUID packageId = UUID.randomUUID();
        when(scenarioLibraryService.getLibrary(
                any(),
                any(),
                eq("prod"),
                eq("core"),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                eq("score"),
                eq("asc"),
                any(),
                any()
        )).thenReturn(Mono.just(library(packageId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library")
                        .queryParam("environment", "prod")
                        .queryParam("query", "core")
                        .queryParam("sort", "score")
                        .queryParam("direction", "asc")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.packages[0].id").isEqualTo(packageId.toString())
                .jsonPath("$.packages[0].code").isEqualTo("core-banking")
                .jsonPath("$.selectedPackage.code").isEqualTo("core-banking")
                .jsonPath("$.filters.sort").isEqualTo("score")
                .jsonPath("$.filters.direction").isEqualTo("asc");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldStartScenarioPackageRun() {
        UUID packageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(scenarioLibraryService.runPackage(eq(packageId), any()))
                .thenReturn(Mono.just(SupportQualityRunStartResponse.builder()
                        .runId(runId)
                        .status("running")
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/runs", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"agentName":"support-agent","modelName":"llama3.1","environment":"prod"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.status").isEqualTo("running");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldApproveScenarioPackageWithPublishPermission() {
        UUID packageId = UUID.randomUUID();
        when(scenarioLibraryService.approve(eq(packageId), any()))
                .thenReturn(Mono.just(detail(packageId)));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/approve", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"comment":"approved"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(packageId.toString())
                .jsonPath("$.approvalStatus").isEqualTo("approved");

        verify(permissionService).require("AGENTOPS_MODEL_PUBLISH");
    }

    @Test
    void shouldUpdateScenarioPackageQualityPolicy() {
        UUID packageId = UUID.randomUUID();
        when(scenarioLibraryService.updateQualityPolicy(eq(packageId), any()))
                .thenReturn(Mono.just(detail(packageId)));

        webTestClient.patch()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/quality-policy", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"profileCode":"strict","scoreMin":85,"coverageMin":80,"maxFailed30d":1,"staleAfterDays":5,"reviewSlaHours":24}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(packageId.toString())
                .jsonPath("$.code").isEqualTo("core-banking");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldSaveScenarioLibraryView() {
        UUID viewId = UUID.randomUUID();
        when(scenarioLibraryService.saveView(any()))
                .thenReturn(Mono.just(ScenarioLibraryResponse.SavedViewDto.builder()
                        .id(viewId)
                        .name("Критичные пакеты")
                        .filters(Map.of("status", "qa_review"))
                        .owner("QA")
                        .updatedAt(OffsetDateTime.now())
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/saved-views")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"name":"Критичные пакеты","filters":{"status":"qa_review"}}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(viewId.toString())
                .jsonPath("$.name").isEqualTo("Критичные пакеты")
                .jsonPath("$.filters.status").isEqualTo("qa_review");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldApplyBulkScenarioPackageAction() {
        UUID firstPackageId = UUID.randomUUID();
        UUID secondPackageId = UUID.randomUUID();
        when(scenarioLibraryService.applyBulkAction(any()))
                .thenReturn(Mono.just(ScenarioPackageBulkActionResponse.builder()
                        .requested(2)
                        .updated(2)
                        .packageIds(List.of(firstPackageId, secondPackageId))
                        .action("request_approval")
                        .build()));

        webTestClient.patch()
                .uri("/api/v1/agentops/scenario-library/packages/bulk")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"packageIds":["%s","%s"],"action":"request_approval","reasonCode":"bulk_qa_review"}
                        """.formatted(firstPackageId, secondPackageId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.requested").isEqualTo(2)
                .jsonPath("$.updated").isEqualTo(2)
                .jsonPath("$.action").isEqualTo("request_approval");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    private ScenarioLibraryResponse library(UUID packageId) {
        ScenarioLibraryResponse.PackageRowDto row = ScenarioLibraryResponse.PackageRowDto.builder()
                .id(packageId)
                .code("core-banking")
                .name("Базовый банкинг")
                .domainCode("banking")
                .checkType("functional")
                .agentType("support-agent")
                .agentLevels(List.of("L2-L4"))
                .scenarioCount(152)
                .coverage(BigDecimal.valueOf(87))
                .averageScore(BigDecimal.valueOf(82.6))
                .runs30d(14)
                .passed30d(13)
                .failed30d(1)
                .lifecycleStatus("approved")
                .approvalStatus("approved")
                .version("v2.3.1")
                .owner("QA")
                .tags(List.of("banking"))
                .build();
        return ScenarioLibraryResponse.builder()
                .header(ScenarioLibraryResponse.HeaderDto.builder()
                        .environment("prod")
                        .generatedAt(OffsetDateTime.now())
                        .title("Пакеты сценариев")
                        .subtitle("Каталог")
                        .build())
                .filters(ScenarioLibraryResponse.FilterStateDto.builder()
                        .sort("score")
                        .direction("asc")
                        .page(1)
                        .pageSize(20)
                        .build())
                .kpis(ScenarioLibraryResponse.KpiStripDto.builder()
                        .totalPackages(1)
                        .totalScenarios(152)
                        .averageCoverage(BigDecimal.valueOf(87))
                        .averageScore(BigDecimal.valueOf(82.6))
                        .runs30d(14)
                        .failed30d(1)
                        .approvedPackages(1)
                        .reviewPackages(0)
                        .build())
                .levelOptions(List.of())
                .checkTypeOptions(List.of())
                .domainOptions(List.of())
                .agentTypeOptions(List.of())
                .statusOptions(List.of())
                .ownerOptions(List.of())
                .packages(List.of(row))
                .selectedPackage(detail(packageId))
                .page(ScenarioLibraryResponse.PageDto.builder()
                        .page(1)
                        .pageSize(20)
                        .totalItems(1)
                        .totalPages(1)
                        .build())
                .build();
    }

    private ScenarioLibraryResponse.PackageDetailDto detail(UUID packageId) {
        return ScenarioLibraryResponse.PackageDetailDto.builder()
                .id(packageId)
                .code("core-banking")
                .name("Базовый банкинг")
                .domainCode("banking")
                .checkType("functional")
                .agentType("support-agent")
                .owner("QA")
                .version("v2.3.1")
                .lifecycleStatus("approved")
                .approvalStatus("approved")
                .summary(ScenarioLibraryResponse.SummaryDto.builder()
                        .scenarioCount(152)
                        .coverage(BigDecimal.valueOf(87))
                        .averageScore(BigDecimal.valueOf(82.6))
                        .runs30d(14)
                        .passed30d(13)
                        .failed30d(1)
                        .build())
                .trend(List.of())
                .scoreDistribution(ScenarioLibraryResponse.ScoreDistributionDto.builder()
                        .total(0)
                        .buckets(List.of())
                        .build())
                .scenarios(List.of())
                .datasets(List.of())
                .baseline(ScenarioLibraryResponse.BaselineDto.builder().configured(false).build())
                .qualityGates(List.of())
                .approval(ScenarioLibraryResponse.ApprovalDto.builder()
                        .status("approved")
                        .lifecycleStatus("approved")
                        .events(List.of())
                        .build())
                .recentFailures(List.of())
                .recommendations(List.of())
                .quickActions(ScenarioLibraryResponse.QuickActionsDto.builder()
                        .canRun(true)
                        .canCopy(true)
                        .canApprove(false)
                        .canRequestApproval(false)
                        .canCompareBaseline(false)
                        .build())
                .tabs(List.of())
                .build();
    }
}
