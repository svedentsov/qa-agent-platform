package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScoringSimulationServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    @Mock
    private ScoringEngine scoringEngine;

    @Mock
    private ScoringSimulationResponseMapper responseMapper;

    @Mock
    private ModelValidationRunService validationRunService;

    @Mock
    private MetricValueCollectionService metricValueCollectionService;

    private ScoringSimulationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new ScoringSimulationService(
                versionRepository,
                scorecardRepository,
                metricResultRepository,
                scoringRuleResolver,
                scoringEngine,
                responseMapper,
                validationRunService,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                new ScoringSettingsResolver(jsonService),
                metricValueCollectionService,
                jsonService
        );
    }

    @Test
    void shouldUseDraftRulesFromSimulationRequest() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.0.0-draft")
                .build();
        EvaluationModelRulesUpdateRequest.MetricRuleRequest requestRule =
                EvaluationModelRulesUpdateRequest.MetricRuleRequest.builder()
                        .metricId(metricId)
                        .groupId(groupId)
                        .weightPercent(BigDecimal.valueOf(100))
                        .minValue(BigDecimal.ZERO)
                        .targetValue(BigDecimal.valueOf(0.9))
                        .warnThreshold(BigDecimal.valueOf(0.7))
                        .failThreshold(BigDecimal.valueOf(0.5))
                        .aggregation("average")
                        .scenarioTypes(List.of("functional"))
                        .impactMode("FULL")
                        .impactWeightFactor(BigDecimal.ONE)
                        .normalizationEnabled(true)
                        .included(true)
                        .sortOrder(1)
                        .build();
        ScoringSimulationRequest request = ScoringSimulationRequest.builder()
                .agentName("support-agent")
                .metricValues(Map.of("accuracy", BigDecimal.valueOf(0.9)))
                .rules(List.of(requestRule))
                .verdictPassThreshold(BigDecimal.valueOf(0.9))
                .verdictWarnThreshold(BigDecimal.valueOf(0.7))
                .verdictFailThreshold(BigDecimal.valueOf(0.5))
                .normalizationConfig(Map.of(
                        "normalizationEnabled", true,
                        "weightingEnabled", true,
                        "missingDataPolicy", "zero_score",
                        "roundingScale", 1,
                        "partialImpactFactor", 0.5
                ))
                .createdBy("qa-owner")
                .build();
        List<ScoringMetricRule> resolvedRules = List.of(ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode("accuracy")
                .weightPercent(BigDecimal.valueOf(100))
                .build());
        ScoringResult scoringResult = ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(90))
                .verdict(ScoreVerdict.PASS)
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0-draft")
                .totalScore(BigDecimal.valueOf(90))
                .verdict("pass")
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolveOverrides(request.rules())).thenReturn(Mono.just(resolvedRules));
        when(scoringEngine.calculate(eq(versionId), eq(resolvedRules), eq(request.metricValues()), any(), any()))
                .thenReturn(scoringResult);
        when(responseMapper.map(version, scoringResult, null)).thenReturn(response);
        when(validationRunService.recordSimulation(versionId, response, "qa-owner")).thenReturn(Mono.empty());

        ScoringSimulationResponse actual = service.simulate(versionId, request).block();

        assertEquals(response, actual);
        verify(scoringRuleResolver, never()).resolve(versionId);
        verify(scoringRuleResolver).resolveOverrides(request.rules());

        ArgumentCaptor<ScoreVerdictThresholds> thresholdsCaptor = ArgumentCaptor.forClass(ScoreVerdictThresholds.class);
        ArgumentCaptor<ScoringSettings> settingsCaptor = ArgumentCaptor.forClass(ScoringSettings.class);
        verify(scoringEngine).calculate(
                eq(versionId),
                eq(resolvedRules),
                eq(request.metricValues()),
                thresholdsCaptor.capture(),
                settingsCaptor.capture()
        );
        assertEquals(BigDecimal.valueOf(0.9), thresholdsCaptor.getValue().passThreshold());
        assertEquals(BigDecimal.valueOf(0.7), thresholdsCaptor.getValue().warnThreshold());
        assertEquals(BigDecimal.valueOf(0.5), thresholdsCaptor.getValue().failThreshold());
        assertEquals(1, settingsCaptor.getValue().safeRoundingScale());
    }

    @Test
    void shouldUseDraftGroupRulesFromSimulationRequest() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.0.0-draft")
                .build();
        EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest groupRequest =
                EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest.builder()
                        .groupId(groupId)
                        .weightPercent(BigDecimal.valueOf(100))
                        .minValue(BigDecimal.ZERO)
                        .targetValue(BigDecimal.ONE)
                        .warnThreshold(BigDecimal.valueOf(0.8))
                        .failThreshold(BigDecimal.valueOf(0.6))
                        .aggregation("average")
                        .impactMode("PARTIAL")
                        .impactWeightFactor(BigDecimal.valueOf(0.5))
                        .normalizationEnabled(true)
                        .hardGate(true)
                        .included(true)
                        .sortOrder(1)
                        .build();
        EvaluationModelRulesUpdateRequest.MetricRuleRequest metricRequest =
                EvaluationModelRulesUpdateRequest.MetricRuleRequest.builder()
                        .metricId(metricId)
                        .groupId(groupId)
                        .weightPercent(BigDecimal.valueOf(100))
                        .targetValue(BigDecimal.valueOf(0.9))
                        .warnThreshold(BigDecimal.valueOf(0.7))
                        .failThreshold(BigDecimal.valueOf(0.5))
                        .aggregation("average")
                        .included(true)
                        .sortOrder(1)
                        .build();
        ScoringSimulationRequest request = ScoringSimulationRequest.builder()
                .metricValues(Map.of("accuracy", BigDecimal.valueOf(0.9)))
                .groupRules(List.of(groupRequest))
                .rules(List.of(metricRequest))
                .createdBy("qa-owner")
                .build();
        List<ScoringGroupRule> resolvedGroupRules = List.of(ScoringGroupRule.builder()
                .groupId(groupId)
                .groupCode("quality")
                .weightPercent(BigDecimal.valueOf(100))
                .impactMode("PARTIAL")
                .build());
        List<ScoringMetricRule> resolvedRules = List.of(ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode("accuracy")
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(100))
                .build());
        ScoringResult scoringResult = ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(45))
                .verdict(ScoreVerdict.WARN)
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0-draft")
                .totalScore(BigDecimal.valueOf(45))
                .verdict("warn")
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(scoringRuleResolver.resolveGroupOverrides(request.groupRules())).thenReturn(Mono.just(resolvedGroupRules));
        when(scoringRuleResolver.resolveOverrides(request.rules())).thenReturn(Mono.just(resolvedRules));
        when(scoringEngine.calculateGrouped(eq(versionId), eq(resolvedGroupRules), eq(resolvedRules), eq(request.metricValues()), any(), any()))
                .thenReturn(scoringResult);
        when(responseMapper.map(version, scoringResult, null)).thenReturn(response);
        when(validationRunService.recordSimulation(versionId, response, "qa-owner")).thenReturn(Mono.empty());

        ScoringSimulationResponse actual = service.simulate(versionId, request).block();

        assertEquals(response, actual);
        verify(scoringRuleResolver).resolveGroupOverrides(request.groupRules());
        verify(scoringEngine).calculateGrouped(eq(versionId), eq(resolvedGroupRules), eq(resolvedRules), eq(request.metricValues()), any(), any());
    }
}
