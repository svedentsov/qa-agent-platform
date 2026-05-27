package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackagePublishRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioPackageStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioLibraryResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioPackageReleaseReadinessResponse;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageReviewer;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageCommentRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageMetadataRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackagePublicationScheduleRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageReviewerRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageRollbackTestRepository;
import com.svedentsov.qa.agentops.domain.scenariolibrary.repository.AgentOpsScenarioPackageVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScenarioPackageReleaseReadinessServiceTest {

    private ScenarioPackageReleaseReadinessService service;

    @Mock
    private ScenarioLibraryService scenarioLibraryService;

    @Mock
    private AgentOpsScenarioPackageMetadataRepository metadataRepository;

    @Mock
    private AgentOpsScenarioPackageVersionRepository versionRepository;

    @Mock
    private AgentOpsScenarioPackageReviewerRepository reviewerRepository;

    @Mock
    private AgentOpsScenarioPackageCommentRepository commentRepository;

    @Mock
    private AgentOpsScenarioPackagePublicationScheduleRepository scheduleRepository;

    @Mock
    private AgentOpsScenarioPackageRollbackTestRepository rollbackTestRepository;

    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    @BeforeEach
    void setUp() {
        service = new ScenarioPackageReleaseReadinessService(
                scenarioLibraryService,
                metadataRepository,
                versionRepository,
                reviewerRepository,
                commentRepository,
                scheduleRepository,
                rollbackTestRepository,
                evidenceArtifactRepository,
                auditService,
                actorResolver,
                new AgentOpsJsonService(new ObjectMapper())
        );
    }

    @Test
    void shouldBlockPublicationWhenRequiredApprovalIsPending() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "qa_review"), reviewers(packageId, "approved", "pending", "pending", "approved"));

        StepVerifier.create(service.getReadiness(packageId, projectId, "production"))
                .assertNext(response -> {
                    assertThat(response.approval().complete()).isFalse();
                    assertThat(response.approval().requiredCount()).isEqualTo(4);
                    assertThat(response.approval().approvedCount()).isEqualTo(2);
                    assertThat(response.readiness().canPublish()).isFalse();
                    assertThat(response.actions().canPublish()).isFalse();
                    assertThat(response.actions().disabledReasons()).isNotEmpty();
                    assertThat(response.checks())
                            .anySatisfy(check -> {
                                assertThat(check.code()).isEqualTo("required_approval");
                                assertThat(check.blocking()).isTrue();
                                assertThat(check.status()).isEqualTo("warning");
                            });
                })
                .verifyComplete();
    }

    @Test
    void shouldAllowPublicationWhenApprovalsAndBlockingChecksPass() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "approved"), reviewers(packageId, "approved", "approved", "approved", "approved"));

        StepVerifier.create(service.getReadiness(packageId, projectId, "production"))
                .assertNext(response -> {
                    assertThat(response.approval().complete()).isTrue();
                    assertThat(response.readiness().canPublish()).isTrue();
                    assertThat(response.actions().canSchedulePublication()).isTrue();
                    assertThat(response.actions().disabledReasons()).isEmpty();
                    assertThat(response.readiness().blockingIssueCount()).isZero();
                })
                .verifyComplete();
    }

    @Test
    void shouldCreateInitialReviewersWithoutPreassignedIds() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "draft", "requested"), List.of());
        when(reviewerRepository.save(any(AgentOpsScenarioPackageReviewer.class)))
                .thenAnswer(invocation -> {
                    AgentOpsScenarioPackageReviewer reviewer = invocation.getArgument(0, AgentOpsScenarioPackageReviewer.class);
                    assertThat(reviewer.getId()).isNull();
                    reviewer.setId(UUID.randomUUID());
                    return Mono.just(reviewer);
                });

        StepVerifier.create(service.getReadiness(packageId, projectId, "production"))
                .assertNext(response -> {
                    assertThat(response.approval().complete()).isFalse();
                    assertThat(response.approval().requiredCount()).isEqualTo(1);
                    assertThat(response.approval().reviewers()).hasSize(1);
                })
                .verifyComplete();

        verify(reviewerRepository).save(any(AgentOpsScenarioPackageReviewer.class));
    }

    @Test
    void shouldExposeCriticalRiskAndStaleDataAsRequiredActions() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "approved", true, true), reviewers(packageId, "approved", "approved", "approved", "approved"));

        StepVerifier.create(service.getReadiness(packageId, projectId, "production"))
                .assertNext(response -> {
                    assertThat(response.readiness().canPublish()).isFalse();
                    assertThat(response.readiness().criticalRiskCount()).isGreaterThanOrEqualTo(1);
                    assertThat(response.readiness().requiredActions())
                            .anySatisfy(action -> assertThat(action.remediationActionCode()).isEqualTo("run-checks"));
                    assertThat(response.checks())
                            .anySatisfy(check -> {
                                assertThat(check.code()).isEqualTo("data_freshness");
                                assertThat(check.dataFreshnessStatus()).isEqualTo("stale");
                            });
                })
                .verifyComplete();
    }

    @Test
    void shouldOrderBlockingReleaseChecksBeforeInformationalChecks() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "qa_review"), reviewers(packageId, "approved", "pending", "pending", "approved"));

        StepVerifier.create(service.getReadiness(packageId, projectId, "production"))
                .assertNext(response -> {
                    List<String> codes = response.checks().stream()
                            .map(ScenarioPackageReleaseReadinessResponse.ReleaseCheckDto::code)
                            .toList();
                    assertThat(codes).startsWith("required_approval", "schema_check", "validation_results");
                    assertThat(response.checks()).isSortedAccordingTo(java.util.Comparator.comparingInt(ScenarioPackageReleaseReadinessResponse.ReleaseCheckDto::displayOrder));
                })
                .verifyComplete();
    }

    @Test
    void publishShouldRejectWhenGateBlocksAndSkipStatusUpdate() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "qa_review"), reviewers(packageId, "approved", "pending", "pending", "approved"));
        when(actorResolver.resolve("qa-lead")).thenReturn(Mono.just("qa-lead"));

        StepVerifier.create(service.publish(packageId, projectId, publishRequest()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(IllegalStateException.class);
                    assertThat(error.getMessage()).isNotBlank();
                })
                .verify();

        verify(scenarioLibraryService, never()).updateStatus(eq(packageId), any(ScenarioPackageStatusUpdateRequest.class));
    }

    @Test
    void publishShouldUpdatePackageStatusWhenGatePasses() {
        UUID packageId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        stubReadiness(packageId, projectId, detail(packageId, "approved", "approved"), reviewers(packageId, "approved", "approved", "approved", "approved"));
        when(actorResolver.resolve("qa-lead")).thenReturn(Mono.just("qa-lead"));
        when(scenarioLibraryService.updateStatus(eq(packageId), any(ScenarioPackageStatusUpdateRequest.class)))
                .thenReturn(Mono.just(detail(packageId, "published", "approved")));
        when(auditService.record(eq(null), eq("agentops_scenario_package"), eq(packageId), eq("release_package_published"), eq("qa-lead"), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.publish(packageId, projectId, publishRequest()))
                .assertNext(response -> {
                    assertThat(response.readiness().canPublish()).isTrue();
                    assertThat(response.actions().canPublish()).isTrue();
                })
                .verifyComplete();

        ArgumentCaptor<ScenarioPackageStatusUpdateRequest> requestCaptor = ArgumentCaptor.forClass(ScenarioPackageStatusUpdateRequest.class);
        verify(scenarioLibraryService).updateStatus(eq(packageId), requestCaptor.capture());
        assertThat(requestCaptor.getValue().approvalStatus()).isEqualTo("approved");
        assertThat(requestCaptor.getValue().lifecycleStatus()).isEqualTo("published");
        assertThat(requestCaptor.getValue().reasonCode()).isEqualTo("release_published");
        assertThat(requestCaptor.getValue().actor()).isEqualTo("qa-lead");
    }

    private void stubReadiness(
            UUID packageId,
            UUID projectId,
            ScenarioLibraryResponse.PackageDetailDto detail,
            List<AgentOpsScenarioPackageReviewer> reviewers
    ) {
        when(scenarioLibraryService.getPackageDetail(packageId, projectId)).thenReturn(Mono.just(detail));
        when(metadataRepository.findByPackageId(packageId)).thenReturn(Mono.empty());
        when(versionRepository.findByPackageIdOrderByCreatedAtDesc(packageId)).thenReturn(Flux.empty());
        when(reviewerRepository.findByPackageIdOrderByRequiredDescRoleCodeAsc(packageId)).thenReturn(Flux.fromIterable(reviewers));
        when(commentRepository.findByPackageIdOrderByCreatedAtDesc(packageId)).thenReturn(Flux.empty());
        when(scheduleRepository.findByPackageIdOrderByCreatedAtDesc(packageId)).thenReturn(Flux.empty());
        when(rollbackTestRepository.findByPackageIdOrderByCreatedAtDesc(packageId)).thenReturn(Flux.empty());
        when(auditService.getAuditEvents("agentops_scenario_package", packageId, 10)).thenReturn(Flux.empty());
    }

    private ScenarioPackagePublishRequest publishRequest() {
        return ScenarioPackagePublishRequest.builder()
                .targetEnvironment("production")
                .strategy("gradual")
                .actor("qa-lead")
                .comment("Готово")
                .build();
    }

    private ScenarioLibraryResponse.PackageDetailDto detail(UUID packageId, String lifecycleStatus, String approvalStatus) {
        return detail(packageId, lifecycleStatus, approvalStatus, false, false);
    }

    private ScenarioLibraryResponse.PackageDetailDto detail(UUID packageId, String lifecycleStatus, String approvalStatus, boolean criticalRisk, boolean stale) {
        return ScenarioLibraryResponse.PackageDetailDto.builder()
                .id(packageId)
                .code("customer-support-suite")
                .name("Пакет поддержки клиентов")
                .description("Регрессионный пакет")
                .domainCode("support")
                .checkType("regression")
                .agentType("support-agent")
                .agentLevels(List.of("L3", "L4"))
                .owner("QA")
                .version("v1.4.0")
                .lifecycleStatus(lifecycleStatus)
                .approvalStatus(approvalStatus)
                .stale(stale)
                .staleReason(stale ? "Данные устарели для production-публикации" : null)
                .runStatus("passed")
                .summary(ScenarioLibraryResponse.SummaryDto.builder()
                        .scenarioCount(128)
                        .coverage(BigDecimal.valueOf(87))
                        .averageScore(BigDecimal.valueOf(91))
                        .runs30d(30)
                        .passed30d(29)
                        .failed30d(1)
                        .build())
                .trend(List.of())
                .scoreDistribution(ScenarioLibraryResponse.ScoreDistributionDto.builder()
                        .total(0)
                        .buckets(List.of())
                        .build())
                .scenarios(List.of(ScenarioLibraryResponse.ScenarioDto.builder()
                        .id(UUID.randomUUID())
                        .code("SC-1")
                        .name("Успешный сценарий")
                        .build()))
                .datasets(List.of(ScenarioLibraryResponse.DatasetDto.builder()
                        .code("support-data")
                        .name("Данные поддержки")
                        .status("valid")
                        .build()))
                .baseline(ScenarioLibraryResponse.BaselineDto.builder().configured(false).build())
                .qualityGates(List.of(ScenarioLibraryResponse.QualityGateDto.builder()
                        .code("coverage")
                        .label("Покрытие")
                        .status("passed")
                        .build()))
                .attentionReasons(criticalRisk ? List.of(ScenarioLibraryResponse.AttentionReasonDto.builder()
                        .code("critical_risk")
                        .label("Критический риск")
                        .severity("critical")
                        .actual("1")
                        .threshold("0")
                        .recommendation("Проверить риск перед публикацией")
                        .build()) : List.of())
                .comparisons(List.of())
                .versions(List.of())
                .approval(ScenarioLibraryResponse.ApprovalDto.builder()
                        .status(approvalStatus)
                        .lifecycleStatus(lifecycleStatus)
                        .approvedBy("qa-lead")
                        .slaDueAt(OffsetDateTime.now().plusDays(1))
                        .events(List.of())
                        .build())
                .recentFailures(List.of())
                .recommendations(List.of())
                .quickActions(ScenarioLibraryResponse.QuickActionsDto.builder()
                        .canRun(true)
                        .canCopy(true)
                        .canApprove(true)
                        .canRequestApproval(true)
                        .canCompareBaseline(false)
                        .build())
                .tabs(List.of())
                .build();
    }

    private List<AgentOpsScenarioPackageReviewer> reviewers(UUID packageId, String qa, String security, String product, String governance) {
        return List.of(
                reviewer(packageId, "qa_lead", "Ведущий QA", qa),
                reviewer(packageId, "security", "Безопасность", security),
                reviewer(packageId, "product_owner", "Владелец продукта", product),
                reviewer(packageId, "ai_governance", "Контроль AI", governance)
        );
    }

    private AgentOpsScenarioPackageReviewer reviewer(UUID packageId, String roleCode, String roleLabel, String status) {
        OffsetDateTime now = OffsetDateTime.now();
        return AgentOpsScenarioPackageReviewer.builder()
                .id(UUID.randomUUID())
                .packageId(packageId)
                .roleCode(roleCode)
                .roleLabel(roleLabel)
                .reviewerId("approved".equals(status) ? "reviewer" : null)
                .reviewerName("approved".equals(status) ? roleLabel : null)
                .status(status)
                .required(true)
                .slaDueAt(now.plusDays(1))
                .actedAt("approved".equals(status) ? now : null)
                .createdAt(now.minusDays(1))
                .updatedAt(now)
                .build();
    }
}
