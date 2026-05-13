package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelConfigurationServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private EvaluationModelQueryService queryService;

    @Mock
    private EvaluationModelValidationService validationService;

    @Mock
    private EvaluationModelHistoryService historyService;

    @Mock
    private ScoreVerdictThresholdService verdictThresholdService;

    private EvaluationModelConfigurationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new EvaluationModelConfigurationService(
                modelRepository,
                versionRepository,
                groupRuleRepository,
                ruleRepository,
                queryService,
                validationService,
                historyService,
                verdictThresholdService,
                new ScoringSettingsResolver(jsonService)
        );
    }

    @Test
    void shouldBuildConfigurationPayload() {
        UUID modelId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID qualityGroupId = UUID.randomUUID();
        UUID safetyGroupId = UUID.randomUUID();
        UUID accuracyMetricId = UUID.randomUUID();
        UUID policyMetricId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();

        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(modelId)
                .version("1.0.0")
                .status("published")
                .formula("Итоговый балл = weighted_sum")
                .createdAt(now.minusDays(2))
                .updatedAt(now.minusDays(1))
                .publishedAt(now.minusHours(12))
                .build();
        AgentOpsEvaluationModel model = AgentOpsEvaluationModel.builder()
                .id(modelId)
                .name("Enterprise Default")
                .status("active")
                .publishedVersionId(versionId)
                .createdAt(now.minusDays(5))
                .updatedAt(now.minusDays(1))
                .build();
        List<AgentOpsEvaluationModelMetricRule> rawRules = List.of(
                rawRule(versionId, accuracyMetricId, qualityGroupId, BigDecimal.valueOf(70), false, 1),
                rawRule(versionId, policyMetricId, safetyGroupId, BigDecimal.valueOf(30), true, 2)
        );
        List<EvaluationModelRuleResponse> enrichedRules = List.of(
                enrichedRule(versionId, accuracyMetricId, qualityGroupId, "accuracy", "Accuracy", "quality", "Quality", BigDecimal.valueOf(70), false, 1),
                enrichedRule(versionId, policyMetricId, safetyGroupId, "policy_compliance", "Policy Compliance", "safety", "Safety", BigDecimal.valueOf(30), true, 2)
        );
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build();
        EvaluationModelHistoryResponse.ModelRunDto simulationRun = EvaluationModelHistoryResponse.ModelRunDto.builder()
                .id(UUID.randomUUID())
                .modelVersionId(versionId)
                .runType("simulation")
                .status("completed")
                .totalScore(BigDecimal.valueOf(72.50))
                .verdict("warn")
                .issues(List.of())
                .details(Map.of("metricCount", 2))
                .createdBy("legacy-unattributed")
                .createdAt(now)
                .build();
        EvaluationModelHistoryResponse history = EvaluationModelHistoryResponse.builder()
                .runs(List.of(simulationRun))
                .auditEvents(List.of(AgentOpsAuditEventResponse.builder()
                        .id(UUID.randomUUID())
                        .entityType("evaluation_model_version")
                        .entityId(versionId)
                        .action("published")
                        .actor("tester")
                        .details(Map.of())
                        .createdAt(now.minusHours(1))
                        .build()))
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(modelRepository.findById(modelId)).thenReturn(Mono.just(model));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.fromIterable(rawRules));
        when(queryService.mapGroupRules(List.of())).thenReturn(Mono.just(List.of()));
        when(queryService.mapRules(rawRules)).thenReturn(Mono.just(enrichedRules));
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(historyService.getHistory(versionId, 10)).thenReturn(Mono.just(history));
        when(verdictThresholdService.resolve(version.getVerdictThresholds()))
                .thenReturn(new ScoreVerdictThresholds(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40)));

        StepVerifier.create(service.getConfiguration(versionId))
                .assertNext(response -> {
                    assertEquals(modelId, response.model().id());
                    assertEquals(versionId, response.version().id());
                    assertEquals(2, response.rules().size());
                    assertEquals(0, BigDecimal.valueOf(100).compareTo(response.weightTree().totalWeightPercent()));
                    assertEquals(2, response.weightTree().groups().size());
                    assertEquals("quality", response.weightTree().groups().getFirst().groupCode());
                    assertEquals("percent_and_ratio", response.formulaPreview().scoreScale());
                    assertEquals(7, response.verdictRanges().size());
                    assertEquals(0, BigDecimal.valueOf(80).compareTo(response.version().verdictPassThreshold()));
                    assertEquals(0, BigDecimal.valueOf(80).compareTo(response.version().verdictTargetThreshold()));
                    assertEquals(0, BigDecimal.valueOf(80).compareTo(response.version().verdictExcellentThreshold()));
                    assertNotNull(response.latestSimulation());
                    assertEquals(0, BigDecimal.valueOf(0.7250).compareTo(response.latestSimulation().totalScoreRatio()));
                    assertEquals(1, response.historySummary().auditEvents().size());
                })
                .verifyComplete();
    }

    private AgentOpsEvaluationModelMetricRule rawRule(
            UUID versionId,
            UUID metricId,
            UUID groupId,
            BigDecimal weight,
            boolean hardGate,
            int sortOrder
    ) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .modelVersionId(versionId)
                .metricId(metricId)
                .groupId(groupId)
                .weightPercent(weight)
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .hardGate(hardGate)
                .included(true)
                .sortOrder(sortOrder)
                .build();
    }

    private EvaluationModelRuleResponse enrichedRule(
            UUID versionId,
            UUID metricId,
            UUID groupId,
            String metricCode,
            String metricName,
            String groupCode,
            String groupName,
            BigDecimal weight,
            boolean hardGate,
            int sortOrder
    ) {
        return EvaluationModelRuleResponse.builder()
                .id(UUID.randomUUID())
                .modelVersionId(versionId)
                .metricId(metricId)
                .groupId(groupId)
                .metricCode(metricCode)
                .metricName(metricName)
                .metricDescription(metricName + " metric")
                .metricUnit("ratio")
                .metricDirection("higher_is_better")
                .groupCode(groupCode)
                .groupName(groupName)
                .groupColor("#2563eb")
                .groupIcon("shield")
                .defaultAggregation("average")
                .sourceType("evaluation")
                .normalization("min_max")
                .weightPercent(weight)
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .hardGate(hardGate)
                .included(true)
                .sortOrder(sortOrder)
                .build();
    }
}
