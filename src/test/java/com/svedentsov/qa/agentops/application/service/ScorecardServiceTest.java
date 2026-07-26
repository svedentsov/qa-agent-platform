package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScorecardServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    @Mock
    private ScoringEngine scoringEngine;

    @Mock
    private ScoringSimulationResponseMapper responseMapper;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private MetricValueCollectionService metricValueCollectionService;

    @Mock
    private RunLineagePersistenceService runLineagePersistenceService;

    @Mock
    private SignalQualityCheckService signalQualityCheckService;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private RunSignalValueService runSignalValueService;

    @Mock
    private RunInspectorRuntimePersistenceService runtimePersistenceService;

    @Mock
    private AgentOpsAlertEvaluationService alertEvaluationService;

    private ScorecardService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new ScorecardService(
                versionRepository,
                scorecardRepository,
                scoringRuleResolver,
                scoringEngine,
                responseMapper,
                jsonService,
                metricResultRepository,
                metricValueCollectionService,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                new ScoringSettingsResolver(jsonService),
                runLineagePersistenceService,
                signalQualityCheckService,
                runReadModelRepository,
                runSignalValueService,
                runtimePersistenceService,
                formulaScoringService(),
                alertEvaluationService
        );
        lenient().when(alertEvaluationService.evaluateAndPersist(any())).thenReturn(Mono.just(0));
        lenient().when(scorecardRepository.findByModelVersionIdAndRunId(any(), any()))
                .thenReturn(Mono.empty());
    }

    private FormulaScoringService formulaScoringService() {
        FormulaScoringService service = new FormulaScoringService(
                new MetricFormulaEvaluator(),
                new VerdictResolver(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40))
        );
        org.springframework.test.util.ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
        return service;
    }

    @Test
    void shouldCalculateAndPersistScorecard() {
        UUID versionId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        ScorecardCalculationRequest request = ScorecardCalculationRequest.builder()
                .agentName("support-agent")
                .agentLevel("L3")
                .periodStart(Instant.parse("2026-04-01T00:00:00Z"))
                .periodEnd(Instant.parse("2026-04-02T00:00:00Z"))
                .metricValues(Map.of("accuracy", BigDecimal.valueOf(0.90)))
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.0.0")
                .build()));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(List.of(ScoringMetricRule.builder().metricCode("accuracy").build())));
        when(signalQualityCheckService.checkBeforeMetricCalculation(eq(versionId), eq(request)))
                .thenReturn(Mono.just(SignalQualityCheckResponse.builder()
                        .metricCalculationStatus("allowed")
                        .build()));
        when(metricValueCollectionService.collect(eq(versionId), any(), eq(request))).thenReturn(Mono.just(new MetricCollectionOutcome(
                request.metricValues(),
                Map.of("accuracy", new CollectedMetricValue(
                        "accuracy",
                        BigDecimal.valueOf(0.90),
                        "provided",
                        BigDecimal.ONE,
                        null,
                        Map.of("source", "request.metricValues")
                ))
        )));
        when(scoringEngine.calculate(eq(versionId), any(), eq(request.metricValues()), any(), any())).thenReturn(ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(100))
                .verdict(ScoreVerdict.PASS)
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build());
        when(responseMapper.map(any(), any())).thenReturn(ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0")
                .totalScore(BigDecimal.valueOf(100))
                .verdict("pass")
                .metricScores(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricCode("accuracy")
                        .metricName("Accuracy")
                        .groupCode("quality")
                        .groupName("Quality")
                        .contribution(BigDecimal.valueOf(100))
                        .status(MetricScoreStatus.PASS.name().toLowerCase())
                        .build()))
                .hardGateResults(List.of())
                .build());
        when(scorecardRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsScorecard scorecard = invocation.getArgument(0);
            scorecard.setId(scorecardId);
            scorecard.setCalculatedAt(OffsetDateTime.now());
            return Mono.just(scorecard);
        });
        when(metricResultRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> Flux.fromIterable(invocation.getArgument(0)));
        when(runLineagePersistenceService.persistScorecardLineage(any(), any(), any())).thenReturn(Mono.empty());

        var response = service.calculateAndSave(versionId, request).block();

        assertEquals(scorecardId, response.id());
        assertEquals("support-agent", response.agentName());
        assertEquals("pass", response.verdict());

        ArgumentCaptor<AgentOpsScorecard> captor = ArgumentCaptor.forClass(AgentOpsScorecard.class);
        verify(scorecardRepository).save(captor.capture());
        assertEquals(versionId, captor.getValue().getModelVersionId());
        assertEquals("support-agent", captor.getValue().getAgentName());
    }

    @Test
    void shouldBlockMetricCollectionWhenSignalQualityFails() {
        UUID versionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ScorecardCalculationRequest request = ScorecardCalculationRequest.builder()
                .runId(runId)
                .agentName("support-agent")
                .metricValues(Map.of("accuracy", BigDecimal.valueOf(0.90)))
                .build();
        SignalQualityCheckResponse blockedCheck = SignalQualityCheckResponse.builder()
                .id(UUID.randomUUID())
                .metricCalculationStatus("blocked")
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.0.0")
                .build()));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(List.of(ScoringMetricRule.builder().metricCode("accuracy").build())));
        when(signalQualityCheckService.checkBeforeMetricCalculation(eq(versionId), eq(request))).thenReturn(Mono.just(blockedCheck));
        when(signalQualityCheckService.isBlocked(blockedCheck)).thenReturn(true);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.calculateAndSave(versionId, request).block()
        );

        assertEquals("Metric calculation blocked by signal quality check " + blockedCheck.id(), exception.getMessage());
        verify(metricValueCollectionService, never()).collect(eq(versionId), any(), eq(request));
    }

    @Test
    void shouldReturnExistingScorecardForSameRunAndModelWithoutRecalculation() {
        UUID versionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        ScorecardCalculationRequest request = ScorecardCalculationRequest.builder()
                .runId(runId)
                .agentName("test-case-generator")
                .metricValues(Map.of())
                .collectMissingValues(true)
                .build();
        AgentOpsScorecard existing = AgentOpsScorecard.builder()
                .id(scorecardId)
                .modelVersionId(versionId)
                .runId(runId)
                .agentName("test-case-generator")
                .totalScore(BigDecimal.valueOf(42))
                .verdict("warn")
                .calculatedAt(OffsetDateTime.now())
                .build();

        when(scorecardRepository.findByModelVersionIdAndRunId(versionId, runId))
                .thenReturn(Mono.just(existing));

        var response = service.calculateAndSave(versionId, request).block();

        assertEquals(scorecardId, response.id());
        assertEquals(BigDecimal.valueOf(42), response.totalScore());
        verify(versionRepository, never()).findById(any(UUID.class));
        verify(metricValueCollectionService, never()).collect(any(), any(), any());
        verify(scorecardRepository, never()).save(any());
    }
}
