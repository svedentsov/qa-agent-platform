package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricDomainOverviewResponse;
import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.agentops.domain.audit.repository.AgentOpsAuditEventRepository;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MetricDomainOverviewServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID DOMAIN_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID PROFILE_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID PARENT_PROFILE_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID DRAFT_VERSION_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID PUBLISHED_VERSION_ID = UUID.fromString("40000000-0000-0000-0000-000000000002");

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsAuditEventRepository auditEventRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private DomainProfileQueryService domainProfileQueryService;

    @Mock
    private EvaluationModelConfigurationService configurationService;

    private AgentOpsJsonService jsonService;

    private MetricDomainOverviewService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        service = new MetricDomainOverviewService(
                domainRepository,
                modelRepository,
                versionRepository,
                metricDefinitionRepository,
                auditEventRepository,
                scorecardRepository,
                domainProfileQueryService,
                configurationService,
                jsonService
        );
    }

    @Test
    void shouldReturnDomainWithoutProfiles() {
        AgentOpsEvaluationDomain domain = AgentOpsEvaluationDomain.builder()
                .id(DOMAIN_ID)
                .code("research")
                .name("Research")
                .description("Внутренние исследовательские агенты")
                .domainType("internal")
                .status("active")
                .build();

        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(domain));
        when(modelRepository.findDomainProfiles(PROJECT_ID, null)).thenReturn(Flux.empty());
        when(domainProfileQueryService.getWorkspace(PROJECT_ID, "research", null, null))
                .thenReturn(Mono.just(emptyWorkspace()));
        when(auditEventRepository.findDomainAuditEvents(PROJECT_ID, DOMAIN_ID, "research", 25))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getOverview(PROJECT_ID, null, null, null, null, null, null, null, null))
                .assertNext(response -> {
                    assertThat(response.domains()).hasSize(1);
                    assertThat(response.domains().getFirst().domainType()).isEqualTo("internal");
                    assertThat(response.domains().getFirst().activeMetricCount()).isZero();
                    assertThat(response.inspector().relatedProfiles()).isEmpty();
                    assertThat(response.summary().internalDomains()).isEqualTo(1);
                })
                .verifyComplete();
    }

    @Test
    void shouldApplyQueryStatusTypeAndRequestedDomainFilters() {
        AgentOpsEvaluationDomain support = domain("customer-support", "Customer Support", "business", "active");
        AgentOpsEvaluationDomain rag = domain("rag", "RAG", "technical", "draft");
        rag.setDescription("Retrieval evaluation domain");

        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(support, rag));
        when(modelRepository.findDomainProfiles(PROJECT_ID, null)).thenReturn(Flux.empty());
        when(domainProfileQueryService.getWorkspace(PROJECT_ID, "rag", null, null))
                .thenReturn(Mono.just(emptyWorkspace("rag")));
        when(auditEventRepository.findDomainAuditEvents(PROJECT_ID, DOMAIN_ID, "rag", 25))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getOverview(PROJECT_ID, "rag", "retrieval", "draft", "technical", null, null, null, null))
                .assertNext(response -> {
                    assertThat(response.selectedDomainCode()).isEqualTo("rag");
                    assertThat(response.domains()).singleElement()
                            .satisfies(row -> {
                                assertThat(row.domainCode()).isEqualTo("rag");
                                assertThat(row.domainType()).isEqualTo("technical");
                                assertThat(row.status()).isEqualTo("draft");
                            });
                    assertThat(response.summary().technicalDomains()).isEqualTo(1);
                })
                .verifyComplete();
    }

    @Test
    void shouldPropagateConfigurationLoadError() {
        AgentOpsEvaluationDomain domain = domain("customer-support", "Customer Support", "business", "active");
        AgentOpsEvaluationModel profile = AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .name("CS Quality")
                .profileCode("cs-quality")
                .domainCode("customer-support")
                .status("active")
                .draftVersionId(DRAFT_VERSION_ID)
                .build();
        AgentOpsEvaluationModelVersion draft = version(DRAFT_VERSION_ID, "v2-draft", "draft");

        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(domain));
        when(modelRepository.findDomainProfiles(PROJECT_ID, null)).thenReturn(Flux.just(profile));
        when(versionRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(draft));
        when(configurationService.getConfiguration(DRAFT_VERSION_ID))
                .thenReturn(Mono.error(new IllegalStateException("configuration unavailable")));

        StepVerifier.create(service.getOverview(PROJECT_ID, null, null, null, null, null, null, null, null))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("configuration unavailable"))
                .verify();
    }

    @Test
    void shouldPreferDraftVersionAndCalculateInheritanceSummary() {
        AgentOpsEvaluationDomain domain = domain("customer-support", "Customer Support", "business", "active");
        AgentOpsEvaluationModel profile = AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .name("CS Quality")
                .profileCode("cs-quality")
                .domainCode("customer-support")
                .status("active")
                .baseProfile(true)
                .inheritsFromModelId(PARENT_PROFILE_ID)
                .overrideCountCache(1)
                .draftVersionId(DRAFT_VERSION_ID)
                .publishedVersionId(PUBLISHED_VERSION_ID)
                .build();
        AgentOpsEvaluationModelVersion draft = version(DRAFT_VERSION_ID, "v2-draft", "draft");

        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(domain));
        when(modelRepository.findDomainProfiles(PROJECT_ID, null)).thenReturn(Flux.just(profile));
        when(versionRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(draft));
        when(configurationService.getConfiguration(DRAFT_VERSION_ID)).thenReturn(Mono.just(configuration(DRAFT_VERSION_ID, "v2-draft", 3)));
        when(scorecardRepository.findLatest(DRAFT_VERSION_ID, PROJECT_ID, null, null, null)).thenReturn(Mono.empty());
        when(domainProfileQueryService.getWorkspace(PROJECT_ID, "customer-support", PROFILE_ID, null))
                .thenReturn(Mono.just(workspaceWithProfile("customer-support", DRAFT_VERSION_ID)));
        when(auditEventRepository.findDomainAuditEvents(PROJECT_ID, DOMAIN_ID, "customer-support", 25)).thenReturn(Flux.empty());
        when(auditEventRepository.findAuditEvents("evaluation_domain_profile", PROFILE_ID, 5)).thenReturn(Flux.empty());
        when(auditEventRepository.findAuditEvents("evaluation_model_version", DRAFT_VERSION_ID, 5)).thenReturn(Flux.empty());

        StepVerifier.create(service.getOverview(PROJECT_ID, null, null, null, null, null, null, null, null))
                .assertNext(response -> {
                    assertThat(response.domains()).singleElement()
                            .satisfies(row -> {
                                assertThat(row.selectedVersionId()).isEqualTo(DRAFT_VERSION_ID);
                                assertThat(row.activeMetricCount()).isEqualTo(3);
                                assertThat(row.inheritance().enabled()).isTrue();
                                assertThat(row.inheritance().inheritedCount()).isEqualTo(2);
                                assertThat(row.inheritance().overriddenCount()).isEqualTo(1);
                                assertThat(row.inheritance().inheritedPercent()).isEqualByComparingTo("66.7");
                            });
                    assertThat(response.inspector().relatedProfiles()).singleElement()
                            .satisfies(related -> {
                                assertThat(related.selectedVersionId()).isEqualTo(DRAFT_VERSION_ID);
                                assertThat(related.selectedVersionStatus()).isEqualTo("draft");
                            });
                    assertThat(response.inspector().scoringModel().version()).isEqualTo("v2-draft");
                })
                .verifyComplete();
    }

    @Test
    void shouldMergeAndSortDomainProfileAndVersionHistory() {
        AgentOpsEvaluationDomain domain = domain("customer-support", "Customer Support", "business", "active");
        AgentOpsEvaluationModel profile = AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .name("CS Quality")
                .profileCode("cs-quality")
                .domainCode("customer-support")
                .status("active")
                .draftVersionId(DRAFT_VERSION_ID)
                .build();
        AgentOpsEvaluationModelVersion draft = version(DRAFT_VERSION_ID, "v1", "draft");

        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(domain));
        when(modelRepository.findDomainProfiles(PROJECT_ID, null)).thenReturn(Flux.just(profile));
        when(versionRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(draft));
        when(configurationService.getConfiguration(DRAFT_VERSION_ID)).thenReturn(Mono.just(configuration(DRAFT_VERSION_ID, "v1", 1)));
        when(scorecardRepository.findLatest(DRAFT_VERSION_ID, PROJECT_ID, null, null, null)).thenReturn(Mono.empty());
        when(domainProfileQueryService.getWorkspace(PROJECT_ID, "customer-support", PROFILE_ID, null))
                .thenReturn(Mono.just(workspaceWithProfile("customer-support", DRAFT_VERSION_ID)));
        when(auditEventRepository.findDomainAuditEvents(PROJECT_ID, DOMAIN_ID, "customer-support", 25))
                .thenReturn(Flux.just(audit("evaluation_domain", DOMAIN_ID, "update", "2026-05-14T08:00:00Z")));
        when(auditEventRepository.findAuditEvents("evaluation_domain_profile", PROFILE_ID, 5))
                .thenReturn(Flux.just(audit("evaluation_domain_profile", PROFILE_ID, "create", "2026-05-14T10:00:00Z")));
        when(auditEventRepository.findAuditEvents("evaluation_model_version", DRAFT_VERSION_ID, 5))
                .thenReturn(Flux.just(audit("evaluation_model_version", DRAFT_VERSION_ID, "publish", "2026-05-14T09:00:00Z")));

        StepVerifier.create(service.getOverview(PROJECT_ID, null, null, null, null, null, null, null, null))
                .assertNext(response -> {
                    assertThat(response.inspector().history())
                            .extracting(MetricDomainOverviewResponse.MetricDomainHistoryEventDto::label)
                            .containsExactly("Создание профиля", "Публикация версии модели", "Изменение домена");
                })
                .verifyComplete();

        verify(auditEventRepository).findDomainAuditEvents(PROJECT_ID, DOMAIN_ID, "customer-support", 25);
    }

    private DomainProfilesWorkspaceResponse emptyWorkspace() {
        return emptyWorkspace("research");
    }

    private DomainProfilesWorkspaceResponse emptyWorkspace(String selectedDomainCode) {
        return DomainProfilesWorkspaceResponse.builder()
                .domains(List.of())
                .profiles(List.of())
                .environments(List.of())
                .selectedDomainCode(selectedDomainCode)
                .matrix(DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                        .groups(List.of())
                        .conflicts(List.of())
                        .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                                .includedGroupWeight(BigDecimal.ZERO)
                                .includedMetricWeight(BigDecimal.ZERO)
                                .groupCount(0)
                                .metricCount(0)
                                .overriddenCount(0)
                                .conflictCount(0)
                                .build())
                        .build())
                .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                        .supportedAgentTypes(List.of())
                        .conflicts(List.of())
                        .environmentOverrides(List.of())
                        .auditHighlights(List.of())
                        .build())
                .preview(Map.of())
                .build();
    }

    private DomainProfilesWorkspaceResponse workspaceWithProfile(String selectedDomainCode, UUID selectedVersionId) {
        DomainProfilesWorkspaceResponse.ProfileDto profile = DomainProfilesWorkspaceResponse.ProfileDto.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .name("CS Quality")
                .profileCode("cs-quality")
                .domainCode(selectedDomainCode)
                .status("active")
                .baseProfile(true)
                .draftVersionId(selectedVersionId)
                .selectedVersionId(selectedVersionId)
                .supportedAgentTypes(List.of("Chat Agent"))
                .build();
        return DomainProfilesWorkspaceResponse.builder()
                .domains(List.of())
                .profiles(List.of(profile))
                .environments(List.of())
                .selectedDomainCode(selectedDomainCode)
                .selectedProfileId(PROFILE_ID)
                .matrix(DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                        .groups(List.of())
                        .conflicts(List.of())
                        .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                                .includedGroupWeight(BigDecimal.ZERO)
                                .includedMetricWeight(BigDecimal.valueOf(100))
                                .groupCount(0)
                                .metricCount(0)
                                .overriddenCount(0)
                                .conflictCount(0)
                                .build())
                        .build())
                .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                        .profile(profile)
                        .supportedAgentTypes(List.of())
                        .conflicts(List.of())
                        .environmentOverrides(List.of())
                        .auditHighlights(List.of())
                        .build())
                .preview(Map.of())
                .build();
    }

    private AgentOpsEvaluationDomain domain(String code, String name, String domainType, String status) {
        return AgentOpsEvaluationDomain.builder()
                .id(DOMAIN_ID)
                .code(code)
                .name(name)
                .description(name)
                .domainType(domainType)
                .status(status)
                .build();
    }

    private AgentOpsEvaluationModelVersion version(UUID id, String version, String status) {
        return AgentOpsEvaluationModelVersion.builder()
                .id(id)
                .modelId(PROFILE_ID)
                .version(version)
                .status(status)
                .build();
    }

    private EvaluationModelConfigurationResponse configuration(UUID versionId, String version, int metricCount) {
        List<EvaluationModelRuleResponse> rules = java.util.stream.IntStream.range(0, metricCount)
                .mapToObj(index -> EvaluationModelRuleResponse.builder()
                        .id(UUID.randomUUID())
                        .modelVersionId(versionId)
                        .metricId(UUID.randomUUID())
                        .metricCode("metric-" + index)
                        .metricName("Metric " + index)
                        .weightPercent(BigDecimal.valueOf(100.0 / Math.max(metricCount, 1)))
                        .included(true)
                        .build())
                .toList();
        return EvaluationModelConfigurationResponse.builder()
                .model(EvaluationModelConfigurationResponse.ModelDto.builder()
                        .id(PROFILE_ID)
                        .projectId(PROJECT_ID)
                        .name("CS Quality")
                        .domainCode("customer-support")
                        .build())
                .version(EvaluationModelConfigurationResponse.VersionDto.builder()
                        .id(versionId)
                        .modelId(PROFILE_ID)
                        .version(version)
                        .status("draft")
                        .formula("weighted_sum")
                        .verdictPassThreshold(BigDecimal.valueOf(85))
                        .verdictWarnThreshold(BigDecimal.valueOf(70))
                        .verdictFailThreshold(BigDecimal.valueOf(50))
                        .build())
                .rules(rules)
                .groupRules(List.of())
                .weightTree(EvaluationModelConfigurationResponse.WeightTreeDto.builder()
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .groups(List.of())
                        .build())
                .formulaPreview(EvaluationModelConfigurationResponse.FormulaPreviewDto.builder()
                        .expression("weighted_sum")
                        .scoreScale("percent_and_ratio")
                        .build())
                .verdictRanges(List.of())
                .build();
    }

    private AgentOpsAuditEvent audit(String entityType, UUID entityId, String action, String createdAt) {
        return AgentOpsAuditEvent.builder()
                .id(UUID.randomUUID())
                .projectId(PROJECT_ID)
                .entityType(entityType)
                .entityId(entityId)
                .action(action)
                .actor("qa-owner")
                .details(Json.of("{\"domainCode\":\"customer-support\"}"))
                .createdAt(OffsetDateTime.parse(createdAt))
                .build();
    }
}
