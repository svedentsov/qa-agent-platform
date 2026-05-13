package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomainManagementMatrixServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID DOMAIN_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID PROFILE_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID MODEL_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID VERSION_ID = UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final UUID GROUP_CORRECTNESS = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID GROUP_COVERAGE = UUID.fromString("40000000-0000-0000-0000-000000000002");
    private static final UUID GROUP_SAFETY = UUID.fromString("40000000-0000-0000-0000-000000000003");
    private static final UUID GROUP_COMPLIANCE = UUID.fromString("40000000-0000-0000-0000-000000000004");
    private static final UUID RULE_CORRECTNESS = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID RULE_COVERAGE = UUID.fromString("50000000-0000-0000-0000-000000000002");
    private static final UUID RULE_COMPLIANCE = UUID.fromString("50000000-0000-0000-0000-000000000004");
    private static final UUID METRIC_RULE_ONE = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final UUID METRIC_RULE_TWO = UUID.fromString("60000000-0000-0000-0000-000000000002");

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private DomainProfileQueryService domainProfileQueryService;

    @Mock
    private EvaluationModelConfigurationService configurationService;

    @Mock
    private AgentOpsJsonService jsonService;

    private DomainManagementMatrixService service;

    @BeforeEach
    void setUp() {
        service = new DomainManagementMatrixService(
                domainRepository,
                metricGroupRepository,
                metricDefinitionRepository,
                scorecardRepository,
                domainProfileQueryService,
                configurationService,
                jsonService
        );
    }

    @Test
    void shouldBuildMatrixStatusesInspectorHardGatesAndRealEnvironments() {
        DomainProfilesWorkspaceResponse workspace = workspace();
        EvaluationModelConfigurationResponse configuration = configuration();
        AgentOpsScorecard latestScore = scorecard("Копилот поддержки", BigDecimal.valueOf(91), "PASS");
        AgentOpsScorecard returnsScore = scorecard("Ассистент возвратов", BigDecimal.valueOf(87), "WARN");

        when(domainRepository.findActive()).thenReturn(Flux.just(domain()));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(
                group(GROUP_CORRECTNESS, "correctness", "Корректность", 10),
                group(GROUP_COVERAGE, "coverage", "Покрытие", 20),
                group(GROUP_SAFETY, "safety", "Безопасность", 30),
                group(GROUP_COMPLIANCE, "compliance", "Соответствие", 40)
        ));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(
                metric(GROUP_CORRECTNESS, "correctness-answer"),
                metric(GROUP_CORRECTNESS, "correctness-source"),
                metric(GROUP_COVERAGE, "coverage-context"),
                metric(GROUP_COVERAGE, "coverage-recall"),
                metric(GROUP_SAFETY, "safety-policy"),
                metric(GROUP_COMPLIANCE, "compliance-policy")
        ));
        when(domainProfileQueryService.getWorkspace(eq(PROJECT_ID), eq("customer-support"), isNull(), isNull()))
                .thenReturn(Mono.just(workspace));
        when(domainProfileQueryService.getWorkspace(eq(PROJECT_ID), eq("customer-support"), isNull(), eq("Prod")))
                .thenReturn(Mono.just(workspace));
        when(configurationService.getConfiguration(VERSION_ID)).thenReturn(Mono.just(configuration));
        when(scorecardRepository.findLatest(VERSION_ID, PROJECT_ID, null, null, null)).thenReturn(Mono.just(latestScore));
        when(scorecardRepository.findLatestPerAgent(PROJECT_ID, VERSION_ID, null, null, 500))
                .thenReturn(Flux.just(latestScore, returnsScore), Flux.just(latestScore, returnsScore));

        StepVerifier.create(service.getMatrix(PROJECT_ID, null, null, null, null, null, false))
                .assertNext(response -> {
                    assertThat(response.environments()).containsExactly("Prod", "Stage");
                    assertThat(response.selectedEnvironment()).isEqualTo("Prod");
                    assertThat(response.domains()).hasSize(1);
                    assertThat(response.domains().getFirst().cells())
                            .extracting(DomainManagementMatrixResponse.DomainCellDto::status)
                            .containsExactly("assigned", "partial", "not_assigned", "conflict");
                    assertThat(response.domains().getFirst().cells().get(1).statusLabel()).isEqualTo("Частично");
                    assertThat(response.domains().getFirst().cells().get(1).partialReasons())
                            .contains("1/2 метрик включено.");
                    assertThat(response.domains().getFirst().cells().get(2).statusReason())
                            .isEqualTo("Группа не включена в профиль домена.");
                    assertThat(response.summary().assignedCount()).isEqualTo(1);
                    assertThat(response.summary().partialCount()).isEqualTo(1);
                    assertThat(response.summary().notAssignedCount()).isEqualTo(1);
                    assertThat(response.summary().conflictCount()).isEqualTo(1);
                    assertThat(response.summary().domainsWithConflictsCount()).isEqualTo(1);
                    assertThat(response.summary().partialDomainsCount()).isEqualTo(1);
                    assertThat(response.summary().domainsWithoutProfileCount()).isZero();
                    assertThat(response.domains().getFirst().agentCount()).isEqualTo(2);
                    assertThat(response.selectedDomain().domainCode()).isEqualTo("customer-support");
                    assertThat(response.selectedDomain().modelVersionId()).isEqualTo(VERSION_ID);
                    assertThat(response.selectedProfileId()).isEqualTo(PROFILE_ID);
                    assertThat(response.inspector().profile().id()).isEqualTo(PROFILE_ID);
                    assertThat(response.inspector().formula().expression())
                            .isEqualTo("0.4 x Корректность + 0.3 x Покрытие + 0.2 x Безопасность + 0.1 x Соответствие");
                    assertThat(response.inspector().thresholds().pass()).isEqualByComparingTo("95");
                    assertThat(response.inspector().thresholds().target()).isEqualByComparingTo("97");
                    assertThat(response.inspector().thresholds().excellent()).isEqualByComparingTo("99");
                    assertThat(response.inspector().latestScore().score()).isEqualByComparingTo("91");
                    assertThat(response.inspector().hardGates())
                            .extracting(DomainManagementMatrixResponse.HardGateDto::scope)
                            .containsExactlyInAnyOrder("group", "metric");
                    assertThat(response.inspector().conflicts().getFirst().title()).isEqualTo("Сумма весов групп");
                    assertThat(response.inspector().conflicts().getFirst().suggestedFix()).contains("100%");
                    assertThat(response.inspector().affectedAgents())
                            .extracting(DomainManagementMatrixResponse.AffectedAgentDto::name)
                            .containsExactly("Ассистент возвратов", "Копилот поддержки");
                    assertThat(response.inspector().affectedAgents())
                            .extracting(DomainManagementMatrixResponse.AffectedAgentDto::status)
                            .containsExactly("evaluated", "evaluated");
                })
                .verifyComplete();
    }

    @Test
    void shouldKeepAffectedAgentsEmptyWhenNoRealScorecardsExist() {
        DomainProfilesWorkspaceResponse workspace = workspace("active");

        when(domainRepository.findActive()).thenReturn(Flux.just(domain()));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(
                group(GROUP_CORRECTNESS, "correctness", "Корректность", 10)
        ));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(
                metric(GROUP_CORRECTNESS, "correctness-answer")
        ));
        when(domainProfileQueryService.getWorkspace(eq(PROJECT_ID), eq("customer-support"), isNull(), isNull()))
                .thenReturn(Mono.just(workspace));
        when(domainProfileQueryService.getWorkspace(eq(PROJECT_ID), eq("customer-support"), isNull(), eq("Prod")))
                .thenReturn(Mono.just(workspace));
        when(configurationService.getConfiguration(VERSION_ID)).thenReturn(Mono.just(configuration()));
        when(scorecardRepository.findLatest(VERSION_ID, PROJECT_ID, null, null, null)).thenReturn(Mono.empty());
        when(scorecardRepository.findLatestPerAgent(PROJECT_ID, VERSION_ID, null, null, 500)).thenReturn(Flux.empty());

        StepVerifier.create(service.getMatrix(PROJECT_ID, "customer-support", null, null, null, null, false))
                .assertNext(response -> {
                    assertThat(response.inspector().affectedAgents()).isEmpty();
                    assertThat(response.inspector().supportedAgentTypes())
                            .filteredOn(DomainManagementMatrixResponse.SupportedAgentTypeDto::supported)
                            .hasSize(2);
                    assertThat(response.domains().getFirst().agentCount()).isZero();
                })
                .verifyComplete();
    }

    @Test
    void shouldPropagateWorkspaceErrorsInsteadOfReturningSyntheticRows() {
        IllegalStateException failure = new IllegalStateException("Сбой рабочего пространства");
        when(domainRepository.findActive()).thenReturn(Flux.just(domain()));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        when(domainProfileQueryService.getWorkspace(eq(PROJECT_ID), eq("customer-support"), isNull(), isNull()))
                .thenReturn(Mono.error(failure));

        StepVerifier.create(service.getMatrix(PROJECT_ID, null, null, null, null, null, false))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("Сбой рабочего пространства"))
                .verify();
    }

    private AgentOpsEvaluationDomain domain() {
        return AgentOpsEvaluationDomain.builder()
                .id(DOMAIN_ID)
                .code("customer-support")
                .name("Клиентская поддержка")
                .description("Автоматизация поддержки")
                .sortOrder(10)
                .status("active")
                .build();
    }

    private AgentOpsMetricGroup group(UUID id, String code, String name, int sortOrder) {
        return AgentOpsMetricGroup.builder()
                .id(id)
                .code(code)
                .name(name)
                .displayNameEn(name)
                .sortOrder(sortOrder)
                .active(true)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID groupId, String code) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .groupId(groupId)
                .code(code)
                .name(code)
                .active(true)
                .build();
    }

    private DomainProfilesWorkspaceResponse workspace() {
        return workspace("draft");
    }

    private DomainProfilesWorkspaceResponse workspace(String profileStatus) {
        EvaluationModelGroupRuleResponse correctness = groupRule(
                RULE_CORRECTNESS,
                GROUP_CORRECTNESS,
                "correctness",
                "Корректность",
                "40",
                true,
                true,
                "FULL"
        );
        EvaluationModelGroupRuleResponse coverage = groupRule(
                RULE_COVERAGE,
                GROUP_COVERAGE,
                "coverage",
                "Покрытие",
                "30",
                false,
                true,
                "FULL"
        );
        EvaluationModelGroupRuleResponse compliance = groupRule(
                RULE_COMPLIANCE,
                GROUP_COMPLIANCE,
                "compliance",
                "Соответствие",
                "10",
                false,
                true,
                "FULL"
        );
        DomainProfilesWorkspaceResponse.ConflictDto conflict = DomainProfilesWorkspaceResponse.ConflictDto.builder()
                .code("GROUP_WEIGHT_SUM")
                .severity("high")
                .title("Сумма весов групп")
                .message("Сумма весов не равна 100%")
                .ruleKind("group")
                .ruleId(RULE_COMPLIANCE)
                .affectedEntityName("Соответствие")
                .suggestedFix("Скорректируйте веса включенных групп так, чтобы сумма была 100%.")
                .build();
        DomainProfilesWorkspaceResponse.ProfileDto profile = DomainProfilesWorkspaceResponse.ProfileDto.builder()
                .id(PROFILE_ID)
                .projectId(PROJECT_ID)
                .name("Качество поддержки")
                .description("Профиль поддержки")
                .status(profileStatus)
                .profileCode("support_quality")
                .domainCode("customer-support")
                .draftVersionId(VERSION_ID)
                .selectedVersionId(VERSION_ID)
                .supportedAgentTypes(List.of("Копилот поддержки", "Ассистент возвратов"))
                .overrideCount(1)
                .conflictCount(1)
                .build();

        return DomainProfilesWorkspaceResponse.builder()
                .environments(List.of("unknown", "Prod", "Stage"))
                .selectedDomainCode("customer-support")
                .selectedProfileId(PROFILE_ID)
                .selectedEnvironment("Prod")
                .matrix(DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                        .modelVersionId(VERSION_ID)
                        .version("draft")
                        .status(profileStatus)
                        .groups(List.of(
                                DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                                        .rule(correctness)
                                        .origin("local")
                                        .metrics(List.of(
                                                metricRow(metricRule(METRIC_RULE_ONE, GROUP_CORRECTNESS, "correctness-answer", "Корректность ответа", true, false)),
                                                metricRow(metricRule(METRIC_RULE_TWO, GROUP_CORRECTNESS, "correctness-source", "Корректность источника", true, false))
                                        ))
                                        .build(),
                                DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                                        .rule(coverage)
                                        .origin("local")
                                        .metrics(List.of(
                                                metricRow(metricRule(UUID.randomUUID(), GROUP_COVERAGE, "coverage-context", "Покрытие контекста", true, false)),
                                                metricRow(metricRule(UUID.randomUUID(), GROUP_COVERAGE, "coverage-recall", "Покрытие полноты", false, false))
                                        ))
                                        .build(),
                                DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                                        .rule(compliance)
                                        .origin("local")
                                        .conflict(true)
                                        .metrics(List.of(metricRow(metricRule(UUID.randomUUID(), GROUP_COMPLIANCE, "compliance-policy", "Политика соответствия", true, false))))
                                        .build()
                        ))
                        .totals(DomainProfilesWorkspaceResponse.TotalsDto.builder()
                                .includedGroupWeight(BigDecimal.valueOf(80))
                                .includedMetricWeight(BigDecimal.valueOf(70))
                                .groupCount(3)
                                .metricCount(5)
                                .overriddenCount(1)
                                .conflictCount(1)
                                .build())
                        .conflicts(List.of(conflict))
                        .build())
                .inspector(DomainProfilesWorkspaceResponse.ProfileInspectorDto.builder()
                        .profile(profile)
                        .supportedAgentTypes(List.of(
                                supportedAgent("Копилот поддержки", true),
                                supportedAgent("Ассистент возвратов", true),
                                supportedAgent("Ассистент биллинга", false)
                        ))
                        .conflicts(List.of(conflict))
                        .environmentOverrides(List.of())
                        .auditHighlights(List.of("Черновой профиль"))
                        .build())
                .build();
    }

    private EvaluationModelConfigurationResponse configuration() {
        EvaluationModelGroupRuleResponse correctness = groupRule(
                RULE_CORRECTNESS,
                GROUP_CORRECTNESS,
                "correctness",
                "Корректность",
                "40",
                true,
                true,
                "FULL"
        );
        EvaluationModelGroupRuleResponse coverage = groupRule(
                RULE_COVERAGE,
                GROUP_COVERAGE,
                "coverage",
                "Покрытие",
                "30",
                false,
                true,
                "FULL"
        );
        EvaluationModelGroupRuleResponse safety = groupRule(
                UUID.randomUUID(),
                GROUP_SAFETY,
                "safety",
                "Безопасность",
                "20",
                false,
                true,
                "FULL"
        );
        EvaluationModelGroupRuleResponse compliance = groupRule(
                RULE_COMPLIANCE,
                GROUP_COMPLIANCE,
                "compliance",
                "Соответствие",
                "10",
                false,
                true,
                "FULL"
        );

        return EvaluationModelConfigurationResponse.builder()
                .version(EvaluationModelConfigurationResponse.VersionDto.builder()
                        .id(VERSION_ID)
                        .modelId(MODEL_ID)
                        .version("draft")
                        .status("draft")
                        .verdictFailThreshold(BigDecimal.valueOf(70))
                        .verdictWarnThreshold(BigDecimal.valueOf(85))
                        .verdictPassThreshold(BigDecimal.valueOf(95))
                        .verdictTargetThreshold(BigDecimal.valueOf(97))
                        .verdictExcellentThreshold(BigDecimal.valueOf(99))
                        .build())
                .groupRules(List.of(correctness, coverage, safety, compliance))
                .rules(List.of(metricRule(METRIC_RULE_ONE, GROUP_CORRECTNESS, "correctness-answer", "Корректность ответа", true, true)))
                .weightTree(EvaluationModelConfigurationResponse.WeightTreeDto.builder()
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .groups(List.of(
                                weightGroup(GROUP_CORRECTNESS, "correctness", "Корректность", "40"),
                                weightGroup(GROUP_COVERAGE, "coverage", "Покрытие", "30"),
                                weightGroup(GROUP_SAFETY, "safety", "Безопасность", "20"),
                                weightGroup(GROUP_COMPLIANCE, "compliance", "Соответствие", "10")
                        ))
                        .build())
                .formulaPreview(EvaluationModelConfigurationResponse.FormulaPreviewDto.builder()
                        .expression("weighted_score")
                        .description("Взвешенный балл")
                        .scoreScale("0-100")
                        .build())
                .build();
    }

    private EvaluationModelConfigurationResponse.WeightGroupDto weightGroup(
            UUID groupId,
            String groupCode,
            String groupName,
            String weight
    ) {
        return EvaluationModelConfigurationResponse.WeightGroupDto.builder()
                .groupId(groupId)
                .groupCode(groupCode)
                .groupName(groupName)
                .weightPercent(new BigDecimal(weight))
                .metrics(List.of())
                .build();
    }

    private EvaluationModelGroupRuleResponse groupRule(
            UUID ruleId,
            UUID groupId,
            String groupCode,
            String groupName,
            String weight,
            boolean hardGate,
            boolean included,
            String impactMode
    ) {
        return EvaluationModelGroupRuleResponse.builder()
                .id(ruleId)
                .modelVersionId(VERSION_ID)
                .groupId(groupId)
                .groupCode(groupCode)
                .groupName(groupName)
                .weightPercent(new BigDecimal(weight))
                .failThreshold(BigDecimal.valueOf(70))
                .impactMode(impactMode)
                .hardGate(hardGate)
                .gateMode("blocking")
                .hardGateAction("block")
                .severity("high")
                .included(included)
                .build();
    }

    private EvaluationModelRuleResponse metricRule(
            UUID ruleId,
            UUID groupId,
            String metricCode,
            String metricName,
            boolean included,
            boolean hardGate
    ) {
        return EvaluationModelRuleResponse.builder()
                .id(ruleId)
                .modelVersionId(VERSION_ID)
                .metricId(UUID.randomUUID())
                .groupId(groupId)
                .metricCode(metricCode)
                .metricName(metricName)
                .metricDirection("higher_is_better")
                .groupCode("correctness")
                .groupName("Корректность")
                .weightPercent(BigDecimal.TEN)
                .failThreshold(BigDecimal.valueOf(75))
                .impactMode("FULL")
                .normalizationEnabled(true)
                .hardGate(hardGate)
                .gateMode("blocking")
                .hardGateAction("block")
                .severity("critical")
                .included(included)
                .build();
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto metricRow(EvaluationModelRuleResponse rule) {
        return DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                .rule(rule)
                .origin("local")
                .catalogDomains(List.of())
                .build();
    }

    private DomainProfilesWorkspaceResponse.SupportedAgentTypeDto supportedAgent(String name, boolean supported) {
        return DomainProfilesWorkspaceResponse.SupportedAgentTypeDto.builder()
                .name(name)
                .description(name)
                .level("L3")
                .category("тестирование")
                .supported(supported)
                .tags(List.of())
                .build();
    }

    private AgentOpsScorecard scorecard(String agentName, BigDecimal score, String verdict) {
        return AgentOpsScorecard.builder()
                .id(UUID.randomUUID())
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .agentName(agentName)
                .agentLevel("L3")
                .runId(UUID.randomUUID())
                .totalScore(score)
                .verdict(verdict)
                .calculatedAt(OffsetDateTime.now())
                .build();
    }
}
