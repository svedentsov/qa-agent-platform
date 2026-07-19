package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.request.NormalizationWorkbenchSaveRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.NormalizationWorkbenchResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class NormalizationWorkbenchServiceTest {

    private static final UUID MODEL_ID = UUID.fromString("92000000-0000-0000-0000-000000000001");
    private static final UUID VERSION_ID = UUID.fromString("92000000-0000-0000-0000-000000000002");

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private EvaluationModelQueryService queryService;

    @Mock
    private ScoringSimulationService scoringSimulationService;

    @Mock
    private ScoreVerdictThresholdService verdictThresholdService;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private MetricsHubSnapshotService metricsHubSnapshotService;

    private NormalizationWorkbenchService service;

    @BeforeEach
    void setUp() {
        service = new NormalizationWorkbenchService(
                modelRepository,
                versionRepository,
                ruleRepository,
                groupRuleRepository,
                signalMetricLinkRepository,
                rawSignalRepository,
                metricResultRepository,
                queryService,
                scoringSimulationService,
                new NormalizationFormulaFormatter(),
                new MetricNormalizationService(),
                verdictThresholdService,
                auditService,
                metricsHubSnapshotService,
                authenticatedActorResolver()
        );
        lenient().when(metricsHubSnapshotService.invalidateAll()).thenReturn(Mono.just(0));
        lenient().when(auditService.record(any(), anyString(), any(), anyString(), any(), any())).thenReturn(Mono.empty());
    }

    @Test
    void shouldBuildRowsWithSignalMetadataAndUnitAwareControlRanges() {
        UUID latencyMetricId = UUID.randomUUID();
        UUID latencySignalId = UUID.randomUUID();
        List<EvaluationModelRuleResponse> rules = List.of(
                rule(latencyMetricId, "p95_latency_ms", "P95 задержка", "ms", "lower_is_better",
                        "log_inverse", bd("40"), null, bd("1000"), bd("1800"), bd("3000"), true, 1),
                rule(UUID.randomUUID(), "cost_per_run_usd", "Стоимость запуска", "usd", "lower_is_better",
                        "log_inverse", bd("35"), bd("0"), bd("0.10"), bd("0.25"), bd("0.50"), false, 2),
                rule(UUID.randomUUID(), "policy_passed", "Политика пройдена", "boolean", "boolean_pass",
                        "boolean_pass", bd("25"), null, null, null, null, true, 3)
        );
        stubWorkbench(rules);
        when(signalMetricLinkRepository.findByMetricIds(any(UUID[].class))).thenReturn(Flux.just(
                AgentOpsRawSignalMetricLink.builder()
                        .metricId(latencyMetricId)
                        .signalId(latencySignalId)
                        .role("primary")
                        .confidence(bd("0.97"))
                        .build()
        ));
        when(rawSignalRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(
                AgentOpsRawSignal.builder()
                        .id(latencySignalId)
                        .code("latency_ms")
                        .displayName("Задержка")
                        .build()
        ));

        StepVerifier.create(service.getWorkbench(VERSION_ID, null, 30))
                .assertNext(response -> {
                    assertEquals("1.0.0", response.modelVersion());
                    assertEquals(3, response.rows().size());

                    NormalizationWorkbenchResponse.MetricRowDto latency = row(response, "p95_latency_ms");
                    assertEquals("latency_ms", latency.rawSignalCode());
                    assertEquals("primary", latency.rawSignalRole());
                    assertTrue(latency.invertEnabled());
                    assertEquals("log_inverse", latency.normalization());
                    assertEquals(0, latency.controlRange().min().compareTo(BigDecimal.ZERO));
                    assertEquals(0, latency.controlRange().max().compareTo(bd("3000")));
                    assertEquals(0, latency.controlRange().step().compareTo(BigDecimal.TEN));
                    assertEquals(0, latency.exampleRawValue().compareTo(bd("1500")));

                    NormalizationWorkbenchResponse.MetricRowDto cost = row(response, "cost_per_run_usd");
                    assertEquals(0, cost.controlRange().max().compareTo(bd("0.50")));
                    assertEquals(0, cost.controlRange().step().compareTo(bd("0.01")));

                    NormalizationWorkbenchResponse.MetricRowDto policy = row(response, "policy_passed");
                    assertFalse(policy.invertEnabled());
                    assertEquals(0, policy.controlRange().max().compareTo(BigDecimal.ONE));
                    assertEquals(0, policy.controlRange().step().compareTo(BigDecimal.ONE));
                    assertEquals(0, policy.exampleRawValue().compareTo(BigDecimal.ONE));
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildHistogramWithoutSyntheticDistributionData() {
        EvaluationModelRuleResponse accuracy = rule(UUID.randomUUID(), "accuracy", "Точность", "ratio", "higher_is_better",
                "min_max", bd("100"), bd("0"), bd("1.0"), bd("0.8"), bd("0.5"), false, 1);
        stubWorkbench(List.of(accuracy));
        when(signalMetricLinkRepository.findByMetricIds(any(UUID[].class))).thenReturn(Flux.empty());
        when(metricResultRepository.findDistributionSamples(eq("accuracy"), eq(VERSION_ID), isNull(), any(OffsetDateTime.class), anyInt()))
                .thenReturn(Flux.just(metricResult("accuracy", "0.10"), metricResult("accuracy", "0.50"), metricResult("accuracy", "0.90")));

        StepVerifier.create(service.getWorkbench(VERSION_ID, null, 30))
                .assertNext(response -> {
                    assertEquals(1, response.distributions().size());
                    NormalizationWorkbenchResponse.DistributionDto distribution = response.distributions().getFirst();
                    assertFalse(distribution.empty());
                    assertEquals(3, distribution.sampleCount());
                    assertEquals(0, distribution.p50().compareTo(bd("0.50")));
                    assertEquals(0, distribution.p95().compareTo(bd("0.90")));
                    assertEquals(12, distribution.bins().size());
                    assertNotNull(response.summary());
                    assertTrue(response.summary().hasDistributionData());
                })
                .verifyComplete();
    }

    @Test
    void shouldMapSimulationResponseAndPassWorkbenchFlagsToScoringService() {
        UUID metricId = UUID.randomUUID();
        ScoringSimulationResponse scoringResponse = ScoringSimulationResponse.builder()
                .modelVersionId(VERSION_ID)
                .totalScore(bd("87.50"))
                .totalScoreRatio(bd("0.8750"))
                .verdict("pass")
                .metricScores(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricId(metricId)
                        .metricCode("accuracy")
                        .metricName("Точность")
                        .rawValue(bd("0.91"))
                        .normalizedScore(bd("0.8765"))
                        .weightPercent(bd("100"))
                        .effectiveWeightPercent(bd("100"))
                        .contribution(bd("87.65"))
                        .status("pass")
                        .hardGate(false)
                        .build()))
                .hardGateResults(List.of())
                .summary(ScoringSimulationResponse.SimulationSummaryDto.builder()
                        .hardGatesPassed(0)
                        .hardGatesTotal(0)
                        .topNegativeContributors(List.of())
                        .topPositiveContributors(List.of())
                        .groupBreakdown(List.of())
                        .build())
                .build();
        when(scoringSimulationService.simulate(eq(VERSION_ID), any())).thenReturn(Mono.just(scoringResponse));

        NormalizationWorkbenchSimulationRequest request = NormalizationWorkbenchSimulationRequest.builder()
                .modelVersionId(VERSION_ID)
                .metricValues(Map.of("accuracy", bd("0.91")))
                .createdBy("normalization-workbench-test")
                .build();

        StepVerifier.create(service.simulate(request))
                .assertNext(response -> {
                    assertEquals(VERSION_ID, response.modelVersionId());
                    assertEquals(0, response.totalScore().compareTo(bd("87.50")));
                    assertEquals("pass", response.verdict());
                    assertEquals(1, response.metrics().size());
                    assertEquals(0, response.metrics().get("accuracy").normalizedScore().compareTo(bd("87.65")));
                })
                .verifyComplete();

        ArgumentCaptor<ScoringSimulationRequest> requestCaptor = ArgumentCaptor.forClass(ScoringSimulationRequest.class);
        verify(scoringSimulationService).simulate(eq(VERSION_ID), requestCaptor.capture());
        ScoringSimulationRequest scoringRequest = requestCaptor.getValue();
        assertEquals(Map.of("accuracy", bd("0.91")), scoringRequest.metricValues());
        assertFalse(scoringRequest.collectMissingValues());
        assertTrue(scoringRequest.includeDecisionSummary());
        assertTrue(scoringRequest.includeFormulaExplanation());
    }

    @Test
    void shouldPersistNormalizationSettingsForDraftVersion() {
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule storedRule = AgentOpsEvaluationModelMetricRule.builder()
                .id(ruleId)
                .modelVersionId(VERSION_ID)
                .metricId(metricId)
                .groupId(UUID.randomUUID())
                .weightPercent(bd("60"))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(bd("0.80"))
                .failThreshold(bd("0.50"))
                .normalizationEnabled(true)
                .normalizationOverride("min_max")
                .included(true)
                .sortOrder(1)
                .build();
        AtomicReference<List<AgentOpsEvaluationModelMetricRule>> savedRules = new AtomicReference<>();

        stubWorkbench(List.of(rule(metricId, "accuracy", "Точность", "ratio", "higher_is_better",
                "min_max", bd("75"), BigDecimal.ZERO, bd("0.95"), bd("0.70"), bd("0.40"), false, 1)));
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(VERSION_ID)).thenReturn(Flux.just(storedRule));
        when(ruleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> {
            Iterable<AgentOpsEvaluationModelMetricRule> rules = invocation.getArgument(0);
            List<AgentOpsEvaluationModelMetricRule> saved = StreamSupport.stream(rules.spliterator(), false).toList();
            savedRules.set(saved);
            return Flux.fromIterable(saved);
        });
        when(signalMetricLinkRepository.findByMetricIds(any(UUID[].class))).thenReturn(Flux.empty());

        NormalizationWorkbenchSaveRequest request = NormalizationWorkbenchSaveRequest.builder()
                .modelVersionId(VERSION_ID)
                .updatedBy("qa-owner")
                .rules(List.of(NormalizationWorkbenchSaveRequest.MetricRulePatch.builder()
                        .ruleId(ruleId)
                        .minValue(BigDecimal.ZERO)
                        .targetValue(bd("0.95"))
                        .warnThreshold(bd("0.70"))
                        .failThreshold(bd("0.40"))
                        .weightPercent(bd("75"))
                        .normalizationEnabled(true)
                        .normalizationOverride("log")
                        .build()))
                .build();

        StepVerifier.create(service.save(request))
                .assertNext(response -> assertEquals(VERSION_ID, response.modelVersionId()))
                .verifyComplete();

        AgentOpsEvaluationModelMetricRule savedRule = savedRules.get().getFirst();
        assertEquals(0, savedRule.getTargetValue().compareTo(bd("0.95")));
        assertEquals(0, savedRule.getWarnThreshold().compareTo(bd("0.70")));
        assertEquals(0, savedRule.getFailThreshold().compareTo(bd("0.40")));
        assertEquals(0, savedRule.getWeightPercent().compareTo(bd("75")));
        assertEquals("log", savedRule.getNormalizationOverride());
        verify(auditService).record(any(), eq("evaluation_model_version"), eq(VERSION_ID), eq("update_normalization"), eq(ACTOR_ID), any());
    }

    @Test
    void shouldKeepExistingNumericSettingsWhenPatchOmitsOptionalValues() {
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule storedRule = AgentOpsEvaluationModelMetricRule.builder()
                .id(ruleId)
                .modelVersionId(VERSION_ID)
                .metricId(metricId)
                .groupId(UUID.randomUUID())
                .weightPercent(bd("60"))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(bd("0.80"))
                .failThreshold(bd("0.50"))
                .normalizationEnabled(true)
                .normalizationOverride("min_max")
                .included(true)
                .sortOrder(1)
                .build();
        AtomicReference<List<AgentOpsEvaluationModelMetricRule>> savedRules = new AtomicReference<>();

        stubWorkbench(List.of(rule(metricId, "accuracy", "Точность", "ratio", "higher_is_better",
                "min_max", bd("75"), BigDecimal.ZERO, bd("0.95"), bd("0.70"), bd("0.40"), false, 1)));
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(VERSION_ID)).thenReturn(Flux.just(storedRule));
        when(ruleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> {
            Iterable<AgentOpsEvaluationModelMetricRule> rules = invocation.getArgument(0);
            List<AgentOpsEvaluationModelMetricRule> saved = StreamSupport.stream(rules.spliterator(), false).toList();
            savedRules.set(saved);
            return Flux.fromIterable(saved);
        });
        when(signalMetricLinkRepository.findByMetricIds(any(UUID[].class))).thenReturn(Flux.empty());

        NormalizationWorkbenchSaveRequest request = NormalizationWorkbenchSaveRequest.builder()
                .modelVersionId(VERSION_ID)
                .updatedBy("qa-owner")
                .rules(List.of(NormalizationWorkbenchSaveRequest.MetricRulePatch.builder()
                        .ruleId(ruleId)
                        .targetValue(bd("0.95"))
                        .build()))
                .build();

        StepVerifier.create(service.save(request))
                .assertNext(response -> assertEquals(VERSION_ID, response.modelVersionId()))
                .verifyComplete();

        AgentOpsEvaluationModelMetricRule savedRule = savedRules.get().getFirst();
        assertEquals(0, savedRule.getTargetValue().compareTo(bd("0.95")));
        assertEquals(0, savedRule.getMinValue().compareTo(BigDecimal.ZERO));
        assertEquals(0, savedRule.getWarnThreshold().compareTo(bd("0.80")));
        assertEquals(0, savedRule.getFailThreshold().compareTo(bd("0.50")));
        assertEquals(0, savedRule.getWeightPercent().compareTo(bd("60")));
        assertTrue(savedRule.isNormalizationEnabled());
        assertEquals("min_max", savedRule.getNormalizationOverride());
    }

    private void stubWorkbench(List<EvaluationModelRuleResponse> rules) {
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(VERSION_ID)
                .modelId(MODEL_ID)
                .version("1.0.0")
                .status("draft")
                .formula("weighted_sum")
                .build();
        when(versionRepository.findById(VERSION_ID)).thenReturn(Mono.just(version));
        when(versionRepository.findByModelIdOrderByCreatedAtDesc(MODEL_ID)).thenReturn(Flux.just(version));
        when(modelRepository.findById(MODEL_ID)).thenReturn(Mono.just(AgentOpsEvaluationModel.builder()
                .id(MODEL_ID)
                .name("Оценка AgentOps")
                .build()));
        when(ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(VERSION_ID))
                .thenReturn(Flux.just(AgentOpsEvaluationModelMetricRule.builder().id(UUID.randomUUID()).build()));
        when(queryService.mapRules(any())).thenReturn(Mono.just(rules));
        lenient().when(metricResultRepository.findDistributionSamples(anyString(), eq(VERSION_ID), isNull(), any(OffsetDateTime.class), anyInt()))
                .thenReturn(Flux.empty());
        when(verdictThresholdService.resolve(any())).thenReturn(new ScoreVerdictThresholds(
                bd("80"),
                bd("60"),
                bd("40"),
                bd("90"),
                bd("95")
        ));
    }

    private EvaluationModelRuleResponse rule(
            UUID metricId,
            String metricCode,
            String metricName,
            String unit,
            String direction,
            String normalization,
            BigDecimal weight,
            BigDecimal min,
            BigDecimal target,
            BigDecimal warn,
            BigDecimal fail,
            boolean hardGate,
            int sortOrder
    ) {
        return EvaluationModelRuleResponse.builder()
                .id(UUID.randomUUID())
                .modelVersionId(VERSION_ID)
                .metricId(metricId)
                .groupId(UUID.randomUUID())
                .metricCode(metricCode)
                .metricName(metricName)
                .metricUnit(unit)
                .metricDirection(direction)
                .groupCode("quality")
                .groupName("Качество")
                .normalization(normalization)
                .weightPercent(weight)
                .minValue(min)
                .targetValue(target)
                .warnThreshold(warn)
                .failThreshold(fail)
                .normalizationEnabled(true)
                .hardGate(hardGate)
                .included(true)
                .sortOrder(sortOrder)
                .build();
    }

    private NormalizationWorkbenchResponse.MetricRowDto row(
            NormalizationWorkbenchResponse response,
            String metricCode
    ) {
        return response.rows().stream()
                .filter(candidate -> metricCode.equals(candidate.metricCode()))
                .findFirst()
                .orElseThrow();
    }

    private AgentOpsMetricResult metricResult(String metricCode, String value) {
        return AgentOpsMetricResult.builder()
                .metricCode(metricCode)
                .rawValue(bd(value))
                .build();
    }

    private BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
