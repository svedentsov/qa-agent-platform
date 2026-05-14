package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.DomainManagementGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementDomainRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementFormulaSettingsRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainManagementMetricRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileAgentTypesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.DomainProfileEnvironmentOverrideRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomainManagementCommandServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID DOMAIN_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID PROFILE_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID VERSION_ID = UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final UUID GROUP_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private EvaluationModelCommandService evaluationModelCommandService;

    @Mock
    private DomainProfileCommandService domainProfileCommandService;

    @Mock
    private DomainManagementMatrixService matrixService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    @Mock
    private AgentOpsAuditService auditService;

    private DomainManagementCommandService service;

    @BeforeEach
    void setUp() {
        service = new DomainManagementCommandService(
                domainRepository,
                modelRepository,
                versionRepository,
                evaluationModelCommandService,
                domainProfileCommandService,
                matrixService,
                actorResolver,
                auditService
        );
    }

    @Test
    void shouldPersistDomainTypeWhenCreatingDomain() {
        DomainManagementDomainRequest request = DomainManagementDomainRequest.builder()
                .projectId(PROJECT_ID)
                .code("rag")
                .name("RAG")
                .domainType("technical")
                .updatedBy("qa-owner")
                .build();
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("rag")
                .build();

        when(domainRepository.findByCode("rag")).thenReturn(Mono.empty());
        when(actorResolver.resolve("qa-owner")).thenReturn(Mono.just("qa-owner"));
        when(domainRepository.save(org.mockito.ArgumentMatchers.any(AgentOpsEvaluationDomain.class)))
                .thenAnswer(invocation -> {
                    AgentOpsEvaluationDomain domain = invocation.getArgument(0);
                    domain.setId(DOMAIN_ID);
                    return Mono.just(domain);
                });
        when(auditService.record(eq(PROJECT_ID), eq("evaluation_domain"), eq(DOMAIN_ID), eq("create"), eq("qa-owner"), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(Mono.empty());
        when(matrixService.getMatrix(PROJECT_ID, "rag", null, null, null, null, false))
                .thenReturn(Mono.just(matrix));

        StepVerifier.create(service.createDomain(request))
                .expectNext(matrix)
                .verifyComplete();

        ArgumentCaptor<AgentOpsEvaluationDomain> domainCaptor = ArgumentCaptor.forClass(AgentOpsEvaluationDomain.class);
        verify(domainRepository).save(domainCaptor.capture());
        assertThat(domainCaptor.getValue().getDomainType()).isEqualTo("technical");
    }

    @Test
    void shouldUpdateDomainType() {
        AgentOpsEvaluationDomain domain = AgentOpsEvaluationDomain.builder()
                .id(DOMAIN_ID)
                .code("customer-support")
                .name("Customer Support")
                .domainType("business")
                .status("active")
                .build();
        DomainManagementDomainRequest request = DomainManagementDomainRequest.builder()
                .projectId(PROJECT_ID)
                .name("Customer Support")
                .domainType("internal")
                .updatedBy("qa-owner")
                .build();
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("customer-support")
                .build();

        when(domainRepository.findByCode("customer-support")).thenReturn(Mono.just(domain));
        when(actorResolver.resolve("qa-owner")).thenReturn(Mono.just("qa-owner"));
        when(domainRepository.save(org.mockito.ArgumentMatchers.any(AgentOpsEvaluationDomain.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(eq(PROJECT_ID), eq("evaluation_domain"), eq(DOMAIN_ID), eq("update"), eq("qa-owner"), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(Mono.empty());
        when(matrixService.getMatrix(PROJECT_ID, "customer-support", null, null, null, null, false))
                .thenReturn(Mono.just(matrix));

        StepVerifier.create(service.updateDomain("customer-support", request))
                .expectNext(matrix)
                .verifyComplete();

        ArgumentCaptor<AgentOpsEvaluationDomain> domainCaptor = ArgumentCaptor.forClass(AgentOpsEvaluationDomain.class);
        verify(domainRepository).save(domainCaptor.capture());
        assertThat(domainCaptor.getValue().getDomainType()).isEqualTo("internal");
    }

    @Test
    void shouldDelegateGroupRuleUpdatesAndRefreshMatrix() {
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("customer-support")
                .selectedProfileId(PROFILE_ID)
                .environments(List.of("Stage"))
                .build();
        EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest groupRule =
                EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest.builder()
                        .groupId(GROUP_ID)
                        .weightPercent(BigDecimal.valueOf(100))
                        .minValue(BigDecimal.ZERO)
                        .targetValue(BigDecimal.ONE)
                        .warnThreshold(BigDecimal.valueOf(80))
                        .failThreshold(BigDecimal.valueOf(60))
                        .aggregation("average")
                        .impactMode("FULL")
                        .impactWeightFactor(BigDecimal.ONE)
                        .normalizationEnabled(true)
                        .hardGate(true)
                        .included(true)
                        .sortOrder(10)
                        .build();
        DomainManagementGroupRulesUpdateRequest request = DomainManagementGroupRulesUpdateRequest.builder()
                .projectId(PROJECT_ID)
                .environment("Stage")
                .updatedBy("qa-owner")
                .groupRules(List.of(groupRule))
                .build();

        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .domainCode("customer-support")
                .draftVersionId(VERSION_ID)
                .build()));
        when(evaluationModelCommandService.updateGroupRules(eq(VERSION_ID), org.mockito.ArgumentMatchers.any()))
                .thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                        .modelVersionId(VERSION_ID)
                        .status("valid")
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .errors(List.of())
                        .warnings(List.of())
                        .build()));
        when(matrixService.getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, "Stage", null, null, false))
                .thenReturn(Mono.just(matrix));

        StepVerifier.create(service.updateProfileGroupRules(PROFILE_ID, request))
                .expectNext(matrix)
                .verifyComplete();

        ArgumentCaptor<EvaluationModelGroupRulesUpdateRequest> delegateCaptor =
                ArgumentCaptor.forClass(EvaluationModelGroupRulesUpdateRequest.class);
        verify(evaluationModelCommandService).updateGroupRules(eq(VERSION_ID), delegateCaptor.capture());
        assertThat(delegateCaptor.getValue().updatedBy()).isEqualTo("qa-owner");
        assertThat(delegateCaptor.getValue().groupRules()).containsExactly(groupRule);
        verify(matrixService).getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, "Stage", null, null, false);
    }

    @Test
    void shouldRejectMissingGroupRuleList() {
        StepVerifier.create(service.updateProfileGroupRules(PROFILE_ID, DomainManagementGroupRulesUpdateRequest.builder().build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Список правил групп обязателен"))
                .verify();
    }

    @Test
    void shouldRejectProfileWithoutEditableVersion() {
        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .domainCode("customer-support")
                .publishedVersionId(VERSION_ID)
                .build()));

        StepVerifier.create(service.updateProfileGroupRules(PROFILE_ID, DomainManagementGroupRulesUpdateRequest.builder()
                        .groupRules(List.of(EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest.builder()
                                .groupId(GROUP_ID)
                                .included(true)
                                .build()))
                        .build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("нет версии для редактирования"))
                .verify();
    }

    @Test
    void shouldDelegateMetricRuleUpdatesAndRefreshMatrix() {
        UUID metricId = UUID.fromString("50000000-0000-0000-0000-000000000001");
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("customer-support")
                .selectedProfileId(PROFILE_ID)
                .environments(List.of("Stage"))
                .build();
        EvaluationModelRulesUpdateRequest.MetricRuleRequest metricRule =
                EvaluationModelRulesUpdateRequest.MetricRuleRequest.builder()
                        .metricId(metricId)
                        .groupId(GROUP_ID)
                        .weightPercent(BigDecimal.valueOf(100))
                        .minValue(BigDecimal.ZERO)
                        .targetValue(BigDecimal.ONE)
                        .warnThreshold(BigDecimal.valueOf(80))
                        .failThreshold(BigDecimal.valueOf(60))
                        .aggregation("average")
                        .impactMode("FULL")
                        .impactWeightFactor(BigDecimal.ONE)
                        .normalizationEnabled(true)
                        .hardGate(false)
                        .included(true)
                        .sortOrder(10)
                        .build();
        DomainManagementMetricRulesUpdateRequest request = DomainManagementMetricRulesUpdateRequest.builder()
                .projectId(PROJECT_ID)
                .environment("Stage")
                .updatedBy("qa-owner")
                .rules(List.of(metricRule))
                .build();

        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .domainCode("customer-support")
                .draftVersionId(VERSION_ID)
                .build()));
        when(evaluationModelCommandService.updateRules(eq(VERSION_ID), org.mockito.ArgumentMatchers.any()))
                .thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                        .modelVersionId(VERSION_ID)
                        .status("valid")
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .errors(List.of())
                        .warnings(List.of())
                        .build()));
        when(matrixService.getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, "Stage", null, null, false))
                .thenReturn(Mono.just(matrix));

        StepVerifier.create(service.updateProfileMetricRules(PROFILE_ID, request))
                .expectNext(matrix)
                .verifyComplete();

        ArgumentCaptor<EvaluationModelRulesUpdateRequest> delegateCaptor =
                ArgumentCaptor.forClass(EvaluationModelRulesUpdateRequest.class);
        verify(evaluationModelCommandService).updateRules(eq(VERSION_ID), delegateCaptor.capture());
        assertThat(delegateCaptor.getValue().rules()).containsExactly(metricRule);
    }

    @Test
    void shouldDelegateAgentTypeUpdatesAndRefreshMatrix() {
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("customer-support")
                .selectedProfileId(PROFILE_ID)
                .build();
        DomainProfileAgentTypesUpdateRequest request = DomainProfileAgentTypesUpdateRequest.builder()
                .agentTypes(List.of("Support Copilot"))
                .updatedBy("qa-owner")
                .build();
        AgentOpsEvaluationModel profile = AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .domainCode("customer-support")
                .draftVersionId(VERSION_ID)
                .build();

        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(profile));
        when(domainProfileCommandService.updateAgentTypes(PROFILE_ID, request)).thenReturn(Mono.just(DomainProfilesWorkspaceResponse.builder().build()));
        when(matrixService.getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, null, null, null, false)).thenReturn(Mono.just(matrix));

        StepVerifier.create(service.updateProfileAgentTypes(PROFILE_ID, request))
                .expectNext(matrix)
                .verifyComplete();

        verify(domainProfileCommandService).updateAgentTypes(PROFILE_ID, request);
        verify(matrixService).getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, null, null, null, false);
    }

    @Test
    void shouldRejectAgentTypeUpdatesForPublishedOnlyProfile() {
        DomainProfileAgentTypesUpdateRequest request = DomainProfileAgentTypesUpdateRequest.builder()
                .agentTypes(List.of("Support Copilot"))
                .updatedBy("qa-owner")
                .build();

        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .domainCode("customer-support")
                .publishedVersionId(VERSION_ID)
                .build()));

        StepVerifier.create(service.updateProfileAgentTypes(PROFILE_ID, request))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("нет черновой версии"))
                .verify();

        verifyNoInteractions(domainProfileCommandService);
    }

    @Test
    void shouldDelegateEnvironmentOverrideAndRefreshMatrix() {
        UUID overrideRuleId = UUID.fromString("60000000-0000-0000-0000-000000000001");
        DomainManagementMatrixResponse matrix = DomainManagementMatrixResponse.builder()
                .selectedDomainCode("customer-support")
                .selectedProfileId(PROFILE_ID)
                .selectedEnvironment("Stage")
                .build();
        DomainProfileEnvironmentOverrideRequest request = DomainProfileEnvironmentOverrideRequest.builder()
                .ruleId(overrideRuleId)
                .ruleKind("group")
                .environment("Stage")
                .weightPercent(BigDecimal.valueOf(70))
                .updatedBy("qa-owner")
                .build();
        AgentOpsEvaluationModel profile = AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .domainCode("customer-support")
                .draftVersionId(VERSION_ID)
                .build();

        when(versionRepository.findById(VERSION_ID)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(VERSION_ID)
                .modelId(PROFILE_ID)
                .build()));
        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(profile));
        when(domainProfileCommandService.upsertEnvironmentOverride(VERSION_ID, request))
                .thenReturn(Mono.just(DomainProfilesWorkspaceResponse.builder().build()));
        when(matrixService.getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, "Stage", null, null, false))
                .thenReturn(Mono.just(matrix));

        StepVerifier.create(service.upsertEnvironmentOverride(VERSION_ID, request))
                .expectNext(matrix)
                .verifyComplete();

        verify(domainProfileCommandService).upsertEnvironmentOverride(VERSION_ID, request);
        verify(matrixService).getMatrix(PROJECT_ID, "customer-support", PROFILE_ID, "Stage", null, null, false);
    }

    @Test
    void shouldRejectEnvironmentOverrideForPublishedVersion() {
        DomainProfileEnvironmentOverrideRequest request = DomainProfileEnvironmentOverrideRequest.builder()
                .ruleId(UUID.fromString("60000000-0000-0000-0000-000000000001"))
                .ruleKind("group")
                .environment("Stage")
                .updatedBy("qa-owner")
                .build();

        when(versionRepository.findById(VERSION_ID)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(VERSION_ID)
                .modelId(PROFILE_ID)
                .build()));
        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .domainCode("customer-support")
                .publishedVersionId(VERSION_ID)
                .build()));

        StepVerifier.create(service.upsertEnvironmentOverride(VERSION_ID, request))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("черновой версии"))
                .verify();

        verifyNoInteractions(domainProfileCommandService);
    }

    @Test
    void shouldDelegateFormulaSettingsToEvaluationModelVersion() {
        DomainManagementFormulaSettingsRequest request = DomainManagementFormulaSettingsRequest.builder()
                .formula("weighted_score")
                .verdictPassThreshold(BigDecimal.valueOf(95))
                .verdictWarnThreshold(BigDecimal.valueOf(85))
                .verdictFailThreshold(BigDecimal.valueOf(70))
                .updatedBy("qa-owner")
                .build();
        EvaluationModelVersionResponse response = EvaluationModelVersionResponse.builder()
                .id(VERSION_ID)
                .modelId(PROFILE_ID)
                .formula("weighted_score")
                .verdictPassThreshold(BigDecimal.valueOf(95))
                .verdictWarnThreshold(BigDecimal.valueOf(85))
                .verdictFailThreshold(BigDecimal.valueOf(70))
                .build();

        when(evaluationModelCommandService.updateVersion(eq(VERSION_ID), org.mockito.ArgumentMatchers.any()))
                .thenReturn(Mono.just(response));
        when(versionRepository.findById(VERSION_ID)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(VERSION_ID)
                .modelId(PROFILE_ID)
                .build()));
        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .draftVersionId(VERSION_ID)
                .build()));

        StepVerifier.create(service.updateFormulaSettings(VERSION_ID, request))
                .expectNext(response)
                .verifyComplete();

        ArgumentCaptor<EvaluationModelVersionUpdateRequest> delegateCaptor =
                ArgumentCaptor.forClass(EvaluationModelVersionUpdateRequest.class);
        verify(evaluationModelCommandService).updateVersion(eq(VERSION_ID), delegateCaptor.capture());
        assertThat(delegateCaptor.getValue().formula()).isEqualTo("weighted_score");
        assertThat(delegateCaptor.getValue().verdictPassThreshold()).isEqualByComparingTo("95");
        assertThat(delegateCaptor.getValue().verdictWarnThreshold()).isEqualByComparingTo("85");
        assertThat(delegateCaptor.getValue().verdictFailThreshold()).isEqualByComparingTo("70");
        assertThat(delegateCaptor.getValue().updatedBy()).isEqualTo("qa-owner");
    }

    @Test
    void shouldRejectFormulaSettingsForPublishedVersion() {
        DomainManagementFormulaSettingsRequest request = DomainManagementFormulaSettingsRequest.builder()
                .formula("weighted_score")
                .updatedBy("qa-owner")
                .build();

        when(versionRepository.findById(VERSION_ID)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(VERSION_ID)
                .modelId(PROFILE_ID)
                .build()));
        when(modelRepository.findById(PROFILE_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(PROFILE_ID)
                .publishedVersionId(VERSION_ID)
                .build()));

        StepVerifier.create(service.updateFormulaSettings(VERSION_ID, request))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("черновой версии"))
                .verify();

        verifyNoInteractions(evaluationModelCommandService);
    }
}
