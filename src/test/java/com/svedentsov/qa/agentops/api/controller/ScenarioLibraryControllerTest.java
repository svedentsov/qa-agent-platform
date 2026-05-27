package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageBulkActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.ScenarioPackageReleaseReadinessService;
import com.svedentsov.qa.agentops.application.service.ScenarioLibraryService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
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
    private ScenarioPackageReleaseReadinessService releaseReadinessService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new ScenarioLibraryController(scenarioLibraryService, releaseReadinessService, permissionService))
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
    void shouldReturnReleaseReadinessWithViewPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.getReadiness(eq(packageId), any(), eq("production")))
                .thenReturn(Mono.just(releaseReadiness(packageId, false)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness")
                        .queryParam("targetEnvironment", "production")
                        .build(packageId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.packageId").isEqualTo(packageId.toString())
                .jsonPath("$.readiness.canPublish").isEqualTo(false)
                .jsonPath("$.actions.canRunChecks").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(releaseReadinessService).getReadiness(eq(packageId), any(), eq("production"));
    }

    @Test
    void shouldReturnNotFoundWhenReleaseReadinessIsMissing() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.getReadiness(eq(packageId), any(), eq("production")))
                .thenReturn(Mono.empty());

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness")
                        .queryParam("targetEnvironment", "production")
                        .build(packageId))
                .exchange()
                .expectStatus().isNotFound();

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnForbiddenWhenReleaseReadinessPermissionIsMissing() {
        UUID packageId = UUID.randomUUID();
        when(permissionService.require(any()))
                .thenReturn(Mono.error(new AccessDeniedException("нет прав")));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness")
                        .queryParam("targetEnvironment", "production")
                        .build(packageId))
                .exchange()
                .expectStatus().isForbidden();

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldPublishPackageWithPublishPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.publish(eq(packageId), any(), any()))
                .thenReturn(Mono.just(releaseReadiness(packageId, true)));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/publish", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"targetEnvironment":"production","actor":"Ведущий QA"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.packageId").isEqualTo(packageId.toString())
                .jsonPath("$.readiness.canPublish").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_MODEL_PUBLISH");
        verify(releaseReadinessService).publish(eq(packageId), any(), any());
    }

    @Test
    void shouldReturnBadRequestWhenPublishGateRejectsPackage() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.publish(eq(packageId), any(), any()))
                .thenReturn(Mono.error(new IllegalStateException("Publication is blocked")));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/publish", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"targetEnvironment":"production","actor":"Ведущий QA"}
                        """)
                .exchange()
                .expectStatus().isBadRequest();

        verify(permissionService).require("AGENTOPS_MODEL_PUBLISH");
        verify(releaseReadinessService).publish(eq(packageId), any(), any());
    }

    @Test
    void shouldRunReleaseChecksWithEditPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.runChecks(eq(packageId), any(), eq("production"), eq("qa-lead")))
                .thenReturn(Mono.just(releaseReadiness(packageId, false)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness/checks/run")
                        .queryParam("targetEnvironment", "production")
                        .queryParam("actor", "qa-lead")
                        .build(packageId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.packageId").isEqualTo(packageId.toString());

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(releaseReadinessService).runChecks(eq(packageId), any(), eq("production"), eq("qa-lead"));
    }

    @Test
    void shouldAddReleaseCommentWithEditPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.addComment(eq(packageId), any(), eq("production"), any()))
                .thenReturn(Mono.just(releaseReadiness(packageId, false)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness/comments")
                        .queryParam("targetEnvironment", "production")
                        .build(packageId))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"body":"Нужна еще одна проверка","commentType":"question","actor":"qa-lead"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.packageId").isEqualTo(packageId.toString());

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(releaseReadinessService).addComment(eq(packageId), any(), eq("production"), any());
    }

    @Test
    void shouldRecordReleaseReviewerDecisionWithEditPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.decideReviewer(eq(packageId), any(), eq("production"), eq("security"), any()))
                .thenReturn(Mono.just(releaseReadiness(packageId, true)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/release-readiness/reviewers/security/decision")
                        .queryParam("targetEnvironment", "production")
                        .build(packageId))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"status":"approved","comment":"Безопасность согласовала","actor":"security-lead"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.readiness.canPublish").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(releaseReadinessService).decideReviewer(eq(packageId), any(), eq("production"), eq("security"), any());
    }

    @Test
    void shouldSchedulePublicationWithPublishPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.schedulePublication(eq(packageId), any(), any()))
                .thenReturn(Mono.just(releaseReadiness(packageId, true)));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-library/packages/{packageId}/publication-schedule", packageId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"targetEnvironment":"production","strategy":"gradual","actor":"менеджер-релиза"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.actions.canSchedulePublication").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_MODEL_PUBLISH");
        verify(releaseReadinessService).schedulePublication(eq(packageId), any(), any());
    }

    @Test
    void shouldRunRollbackTestWithEditPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.runRollbackTest(eq(packageId), any(), eq("production"), eq("qa-lead")))
                .thenReturn(Mono.just(releaseReadiness(packageId, false)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/rollback-test")
                        .queryParam("targetEnvironment", "production")
                        .queryParam("actor", "qa-lead")
                        .build(packageId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.actions.canRunRollbackTest").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(releaseReadinessService).runRollbackTest(eq(packageId), any(), eq("production"), eq("qa-lead"));
    }

    @Test
    void shouldSendApprovalRemindersWithEditPermission() {
        UUID packageId = UUID.randomUUID();
        when(releaseReadinessService.sendApprovalReminders(eq(packageId), any(), eq("production"), eq("qa-lead")))
                .thenReturn(Mono.just(releaseReadiness(packageId, false)));

        webTestClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/scenario-library/packages/{packageId}/approval-reminders")
                        .queryParam("targetEnvironment", "production")
                        .queryParam("actor", "qa-lead")
                        .build(packageId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.actions.canSendReminders").isEqualTo(true);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(releaseReadinessService).sendApprovalReminders(eq(packageId), any(), eq("production"), eq("qa-lead"));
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

    private ScenarioPackageReleaseReadinessResponse releaseReadiness(UUID packageId, boolean canPublish) {
        return ScenarioPackageReleaseReadinessResponse.builder()
                .header(ScenarioPackageReleaseReadinessResponse.HeaderDto.builder()
                        .packageId(packageId)
                        .code("core-banking")
                        .name("Базовый банкинг")
                        .version("v2.3.1")
                        .targetEnvironment("production")
                        .generatedAt(OffsetDateTime.now())
                        .build())
                .meta(ScenarioPackageReleaseReadinessResponse.MetaStripDto.builder()
                        .affectedAgents(List.of())
                        .affectedAgentCount(0)
                        .targetEnvironment("production")
                        .tags(List.of())
                        .build())
                .tabs(List.of())
                .changes(ScenarioPackageReleaseReadinessResponse.ChangeSummaryDto.builder().build())
                .approval(ScenarioPackageReleaseReadinessResponse.ApprovalProcessDto.builder()
                        .requiredCount(4)
                        .approvedCount(canPublish ? 4 : 2)
                        .complete(canPublish)
                        .reviewers(List.of())
                        .build())
                .checks(List.of())
                .audit(ScenarioPackageReleaseReadinessResponse.AuditTimelineDto.builder()
                        .events(List.of())
                        .totalVisible(0)
                        .build())
                .comments(ScenarioPackageReleaseReadinessResponse.CommentThreadDto.builder()
                        .total(0)
                        .items(List.of())
                        .build())
                .rollbackPlan(ScenarioPackageReleaseReadinessResponse.RollbackPlanDto.builder()
                        .testStatus("not_run")
                        .required(true)
                        .blocking(!canPublish)
                        .build())
                .readiness(ScenarioPackageReleaseReadinessResponse.PublicationReadinessDto.builder()
                        .score(canPublish ? 100 : 72)
                        .blockingIssueCount(canPublish ? 0 : 1)
                        .criticalRiskCount(0)
                        .requiredActionCount(canPublish ? 0 : 2)
                        .canPublish(canPublish)
                        .disabledReasons(canPublish ? List.of() : List.of("Нет обязательных согласований"))
                        .build())
                .publicationOptions(ScenarioPackageReleaseReadinessResponse.PublicationOptionsDto.builder()
                        .targetEnvironment("production")
                        .strategy("standard")
                        .notificationsEnabled(true)
                        .build())
                .artifacts(List.of())
                .relatedItems(List.of())
                .actions(ScenarioPackageReleaseReadinessResponse.ActionStateDto.builder()
                        .canRunChecks(true)
                        .canPublish(canPublish)
                        .canSchedulePublication(canPublish)
                        .canRunRollbackTest(true)
                        .canSendReminders(!canPublish)
                        .disabledReasons(canPublish ? List.of() : List.of("Нет обязательных согласований"))
                        .build())
                .build();
    }
}
