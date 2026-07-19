package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.WhatIfSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.agentops.domain.whatif.entity.AgentOpsWhatIfScenario;
import com.svedentsov.qa.agentops.domain.whatif.repository.AgentOpsWhatIfScenarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class WhatIfSimulationServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private AgentOpsRunSignalValueRepository runSignalValueRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private AgentOpsWhatIfScenarioRepository scenarioRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    @Mock
    private ScoringEngine scoringEngine;

    @Mock
    private ScoringSimulationResponseMapper responseMapper;

    @Mock
    private SignalValueDerivationService derivationService;

    @Mock
    private SourceDataCollectionService sourceDataCollectionService;

    @Mock
    private AgentOpsAuditService auditService;

    private WhatIfSimulationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new WhatIfSimulationService(
                versionRepository,
                scorecardRepository,
                metricResultRepository,
                runSignalValueRepository,
                runReadModelRepository,
                scenarioRepository,
                scoringRuleResolver,
                scoringEngine,
                responseMapper,
                new ScoreVerdictThresholdService(jsonService, BigDecimal.valueOf(70), BigDecimal.valueOf(50), BigDecimal.valueOf(30)),
                new ScoringSettingsResolver(jsonService),
                derivationService,
                sourceDataCollectionService,
                jsonService,
                auditService,
                authenticatedActorResolver(),
                formulaScoringService()
        );
    }

    private FormulaScoringService formulaScoringService() {
        FormulaScoringService service = new FormulaScoringService(
                new MetricFormulaEvaluator(),
                new VerdictResolver(BigDecimal.valueOf(70), BigDecimal.valueOf(50), BigDecimal.valueOf(30))
        );
        org.springframework.test.util.ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
        return service;
    }

    @Test
    void shouldReturnConditionalDecisionAndSavedScenarioId() {
        UUID versionId = UUID.randomUUID();
        UUID savedScenarioId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("v2")
                .build();
        ScoringMetricRule coverageRule = ScoringMetricRule.builder()
                .metricCode("requirements_coverage")
                .metricName("Покрытие требований")
                .gateMode("conditional")
                .hardGate(true)
                .build();
        SignalValueDerivationService.DerivationResult derivation = new SignalValueDerivationService.DerivationResult(
                Map.of("requirement_link_count", BigDecimal.valueOf(2), "requirements_coverage", BigDecimal.valueOf(0.4)),
                Map.of("requirements_coverage", BigDecimal.valueOf(0.4)),
                List.of(),
                List.of(),
                List.of()
        );
        ScoringResult scoringResult = ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(64.9))
                .verdict(ScoreVerdict.CONDITIONAL_PASS)
                .metricScores(List.of())
                .hardGateResults(List.of(HardGateResult.builder()
                        .metricCode("requirements_coverage")
                        .metricName("Покрытие требований")
                        .rawValue(BigDecimal.valueOf(0.4))
                        .failThreshold(BigDecimal.valueOf(0.6))
                        .passed(false)
                        .gateMode("conditional")
                        .status("conditional")
                        .statusLabel("Условно")
                        .build()))
                .build();
        ScoringSimulationResponse scoringResponse = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("v2")
                .totalScore(BigDecimal.valueOf(64.9))
                .totalScoreRatio(BigDecimal.valueOf(0.649))
                .scoreScale("percent_and_ratio")
                .verdict("conditional_pass")
                .metricScores(List.of())
                .hardGateResults(List.of(ScoringSimulationResponse.HardGateResultDto.builder()
                        .metricCode("requirements_coverage")
                        .metricName("Покрытие требований")
                        .rawValue(BigDecimal.valueOf(0.4))
                        .failThreshold(BigDecimal.valueOf(0.6))
                        .passed(false)
                        .gateMode("conditional")
                        .status("conditional")
                        .statusLabel("Условно")
                        .build()))
                .build();
        WhatIfSimulationRequest request = WhatIfSimulationRequest.builder()
                .signalValues(Map.of("requirement_link_count", BigDecimal.valueOf(2)))
                .includeSensitivity(false)
                .saveScenario(true)
                .scenarioName("Coverage gate investigation")
                .createdBy("qa-owner")
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(List.of(coverageRule)));
        when(derivationService.derive(eq(Map.of()), eq(request.signalValues()), eq(request.metricValues()), eq(List.of(coverageRule)), eq(Map.of())))
                .thenReturn(Mono.just(derivation));
        when(scoringEngine.calculate(eq(versionId), eq(List.of(coverageRule)), eq(derivation.metricValues()), any(), any()))
                .thenReturn(scoringResult);
        when(responseMapper.map(version, scoringResult, null)).thenReturn(scoringResponse);
        when(scenarioRepository.findReusableScenario(
                eq(versionId),
                isNull(),
                isNull(),
                eq("Coverage gate investigation"),
                eq(ACTOR_ID)
        )).thenReturn(Mono.empty());
        when(scenarioRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsWhatIfScenario scenario = invocation.getArgument(0);
            scenario.setId(savedScenarioId);
            return Mono.just(scenario);
        });
        when(auditService.record(isNull(), eq("what_if_scenario"), eq(savedScenarioId), eq("create"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());

        WhatIfSimulationResponse response = service.simulate(versionId, request).block();

        assertNotNull(response);
        assertEquals(savedScenarioId, response.savedScenarioId());
        assertEquals("conditional_pass", response.verdict());
        assertEquals("conditional_pass", response.decisionSummary().status());
        assertEquals(List.of("requirements_coverage"), response.decisionSummary().conditionalGateCodes());
    }

    @Test
    void shouldOrderSensitivityByLargestScoreImpact() {
        UUID versionId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("v2")
                .build();
        ScoringMetricRule rule = ScoringMetricRule.builder()
                .metricCode("what_if_score")
                .metricName("What-if score")
                .build();
        List<ScoringMetricRule> rules = List.of(rule);
        WhatIfSimulationRequest request = WhatIfSimulationRequest.builder()
                .signalValues(Map.of(
                        "latency_ms", BigDecimal.valueOf(100),
                        "unsupported_claim_count", BigDecimal.TEN
                ))
                .includeSensitivity(true)
                .sensitivityPercent(BigDecimal.TEN)
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(rules));
        when(derivationService.derive(any(), any(), any(), eq(rules), any()))
                .thenAnswer(invocation -> Mono.just(derivationForSensitivity(invocation.getArgument(1))));
        when(scoringEngine.calculate(eq(versionId), eq(rules), any(), any(), any()))
                .thenAnswer(invocation -> {
                    Map<String, BigDecimal> metricValues = invocation.getArgument(2);
                    return ScoringResult.builder()
                            .modelVersionId(versionId)
                            .totalScore(metricValues.get("what_if_score"))
                            .verdict(ScoreVerdict.PASS)
                            .metricScores(List.of())
                            .hardGateResults(List.of())
                            .build();
                });
        when(responseMapper.map(eq(version), any(), isNull()))
                .thenAnswer(invocation -> {
                    ScoringResult result = invocation.getArgument(1);
                    return ScoringSimulationResponse.builder()
                            .modelVersionId(versionId)
                            .modelVersion("v2")
                            .totalScore(result.totalScore())
                            .totalScoreRatio(result.totalScore().movePointLeft(2))
                            .scoreScale("percent_and_ratio")
                            .verdict("pass")
                            .metricScores(List.of())
                            .hardGateResults(List.of())
                            .build();
                });

        WhatIfSimulationResponse response = service.simulate(versionId, request).block();

        assertNotNull(response);
        assertEquals("latency_ms", response.sensitivity().get(0).signalCode());
        assertEquals(new BigDecimal("30.0000"), response.sensitivity().get(0).maxAbsImpact());
        assertEquals("unsupported_claim_count", response.sensitivity().get(1).signalCode());
        assertEquals(new BigDecimal("5.0000"), response.sensitivity().get(1).maxAbsImpact());
        assertEquals("latency_ms", response.recommendations().getFirst().signalCode());
    }

    private SignalValueDerivationService.DerivationResult derivationForSensitivity(Map<String, BigDecimal> signalValues) {
        BigDecimal latency = signalValues.getOrDefault("latency_ms", BigDecimal.valueOf(100));
        BigDecimal unsupportedClaims = signalValues.getOrDefault("unsupported_claim_count", BigDecimal.TEN);
        BigDecimal score = sensitivityScore(latency, unsupportedClaims);
        return new SignalValueDerivationService.DerivationResult(
                Map.of(
                        "latency_ms", latency,
                        "unsupported_claim_count", unsupportedClaims
                ),
                Map.of("what_if_score", score),
                List.of(
                        signal("latency_ms", "Задержка", latency, "ms"),
                        signal("unsupported_claim_count", "Неподтвержденные утверждения", unsupportedClaims, "count")
                ),
                List.of(),
                List.of()
        );
    }

    private BigDecimal sensitivityScore(BigDecimal latency, BigDecimal unsupportedClaims) {
        if (latency.compareTo(new BigDecimal("90.000000")) == 0) {
            return BigDecimal.valueOf(80);
        }
        if (latency.compareTo(new BigDecimal("110.000000")) == 0) {
            return BigDecimal.valueOf(20);
        }
        if (unsupportedClaims.compareTo(new BigDecimal("9.000000")) == 0) {
            return BigDecimal.valueOf(55);
        }
        if (unsupportedClaims.compareTo(new BigDecimal("11.000000")) == 0) {
            return BigDecimal.valueOf(45);
        }
        return BigDecimal.valueOf(50);
    }

    private WhatIfSimulationResponse.SignalValueDto signal(String code, String displayName, BigDecimal value, String unit) {
        return WhatIfSimulationResponse.SignalValueDto.builder()
                .signalCode(code)
                .displayName(displayName)
                .signalType("raw")
                .currentValue(value)
                .simulatedValue(value)
                .delta(BigDecimal.ZERO)
                .unit(unit)
                .minValue(BigDecimal.ZERO)
                .maxValue(BigDecimal.valueOf(1000))
                .step(BigDecimal.ONE)
                .precision(0)
                .inputType("number")
                .options(List.of())
                .description(displayName)
                .editable(true)
                .source("test")
                .status("available")
                .provenance(Map.of("source", "test"))
                .build();
    }
}
