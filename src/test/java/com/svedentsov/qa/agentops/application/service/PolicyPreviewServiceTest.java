package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.PolicyPreviewResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PolicyPreviewServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    private PolicyPreviewService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        MetricThresholdEvaluator thresholdEvaluator = new MetricThresholdEvaluator();
        ScoringEngine scoringEngine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholdEvaluator),
                thresholdEvaluator,
                new VerdictResolver(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40))
        );
        service = new PolicyPreviewService(
                versionRepository,
                scorecardRepository,
                metricResultRepository,
                scoringRuleResolver,
                scoringEngine,
                new ScoreVerdictThresholdService(jsonService, BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40)),
                new ScoringSettingsResolver(jsonService),
                jsonService,
                formulaScoringService(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40))
        );
    }

    private FormulaScoringService formulaScoringService(BigDecimal pass, BigDecimal warn, BigDecimal fail) {
        FormulaScoringService service = new FormulaScoringService(
                new MetricFormulaEvaluator(),
                new VerdictResolver(pass, warn, fail)
        );
        org.springframework.test.util.ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
        return service;
    }

    @Test
    void shouldReturnEmptyPreviewWhenNoScorecardsExist() {
        UUID versionId = UUID.randomUUID();
        stubPlan(versionId, List.of(rule("accuracy", 100, false, "blocking", "block")));
        when(scorecardRepository.findRecentForPolicyPreview(any(), isNull(), any(), any(), any(), anyInt()))
                .thenReturn(Flux.empty());

        PolicyPreviewResponse response = service.preview(versionId, null, null, 128, null, null, null).block();

        assertEquals(0, response.sampleSize());
        assertEquals("no_data", response.forecastLabel());
        assertTrue(response.warnings().stream().anyMatch(warning -> warning.contains("не найдены скоркарды")));
    }

    @Test
    void shouldCalculateAverageHistogramAndImpactAgainstSavedScores() {
        UUID versionId = UUID.randomUUID();
        UUID firstScorecardId = UUID.randomUUID();
        UUID secondScorecardId = UUID.randomUUID();
        stubPlan(versionId, List.of(rule("accuracy", 100, false, "blocking", "block")));
        when(scorecardRepository.findRecentForPolicyPreview(any(), isNull(), any(), any(), any(), anyInt()))
                .thenReturn(Flux.just(scorecard(firstScorecardId, 80, "pass"), scorecard(secondScorecardId, 70, "fail")));
        when(metricResultRepository.findByScorecardId(firstScorecardId))
                .thenReturn(Flux.just(metricResult(firstScorecardId, "accuracy", 90)));
        when(metricResultRepository.findByScorecardId(secondScorecardId))
                .thenReturn(Flux.just(metricResult(secondScorecardId, "accuracy", 80)));

        PolicyPreviewResponse response = service.preview(versionId, null, null, 128, null, null, null).block();

        assertEquals(2, response.sampleSize());
        assertEquals(0, BigDecimal.valueOf(85).setScale(2).compareTo(response.forecastScore()));
        assertEquals("good", response.forecastLabel());
        assertEquals(0, BigDecimal.TEN.setScale(2).compareTo(response.impact().scoreDelta()));
        assertEquals(1, bucket(response, 80).count());
        assertEquals(1, bucket(response, 90).count());
    }

    @Test
    void shouldAggregateConditionalPassAsReviewAndBlockedSeparately() {
        UUID versionId = UUID.randomUUID();
        UUID reviewScorecardId = UUID.randomUUID();
        UUID blockedScorecardId = UUID.randomUUID();
        stubPlan(versionId, List.of(
                rule("accuracy", 100, false, "blocking", "block"),
                rule("review_gate", 0, true, "conditional", "review"),
                rule("block_gate", 0, true, "blocking", "block")
        ));
        when(scorecardRepository.findRecentForPolicyPreview(any(), isNull(), any(), any(), any(), anyInt()))
                .thenReturn(Flux.just(scorecard(reviewScorecardId, 90, "pass"), scorecard(blockedScorecardId, 90, "pass")));
        when(metricResultRepository.findByScorecardId(reviewScorecardId)).thenReturn(Flux.just(
                metricResult(reviewScorecardId, "accuracy", 90),
                metricResult(reviewScorecardId, "review_gate", 0.65),
                metricResult(reviewScorecardId, "block_gate", 0)
        ));
        when(metricResultRepository.findByScorecardId(blockedScorecardId)).thenReturn(Flux.just(
                metricResult(blockedScorecardId, "accuracy", 90),
                metricResult(blockedScorecardId, "review_gate", 1),
                metricResult(blockedScorecardId, "block_gate", 1)
        ));

        PolicyPreviewResponse response = service.preview(versionId, null, null, 128, null, null, null).block();

        assertEquals(1, verdict(response, "review").count());
        assertEquals(1, verdict(response, "blocked").count());
    }

    @Test
    void shouldCompareAgainstBaselineVersionWhenProvided() {
        UUID currentVersionId = UUID.randomUUID();
        UUID baselineVersionId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        stubPlan(currentVersionId, List.of(rule("accuracy", 100, false, "blocking", "block")));
        stubPlan(baselineVersionId, List.of(rule("accuracy", 50, false, "blocking", "block")));
        when(scorecardRepository.findRecentForPolicyPreview(any(), isNull(), any(), any(), any(), anyInt()))
                .thenReturn(Flux.just(scorecard(scorecardId, 10, "fail")));
        when(metricResultRepository.findByScorecardId(scorecardId))
                .thenReturn(Flux.just(metricResult(scorecardId, "accuracy", 90)));

        PolicyPreviewResponse response = service.preview(currentVersionId, null, null, 128, null, null, baselineVersionId).block();

        assertEquals(baselineVersionId, response.compareVersionId());
        assertEquals(0, BigDecimal.valueOf(45).setScale(2).compareTo(response.impact().scoreDelta()));
    }

    private void stubPlan(UUID versionId, List<ScoringMetricRule> rules) {
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.0.0")
                .build()));
        when(scoringRuleResolver.resolveGroupRules(versionId)).thenReturn(Mono.just(List.of()));
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(rules));
    }

    private PolicyPreviewResponse.HistogramBucketDto bucket(PolicyPreviewResponse response, int start) {
        return response.histogram().stream()
                .filter(item -> item.bucketStart() == start)
                .findFirst()
                .orElseThrow();
    }

    private PolicyPreviewResponse.VerdictDistributionDto verdict(PolicyPreviewResponse response, String verdict) {
        return response.verdictDistribution().stream()
                .filter(item -> verdict.equals(item.verdict()))
                .findFirst()
                .orElseThrow();
    }

    private AgentOpsScorecard scorecard(UUID id, double savedScore, String verdict) {
        return AgentOpsScorecard.builder()
                .id(id)
                .totalScore(BigDecimal.valueOf(savedScore))
                .verdict(verdict)
                .build();
    }

    private AgentOpsMetricResult metricResult(UUID scorecardId, String code, double rawValue) {
        return AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode(code)
                .rawValue(BigDecimal.valueOf(rawValue))
                .build();
    }

    private ScoringMetricRule rule(String code, double weight, boolean hardGate, String gateMode, String hardGateAction) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(UUID.randomUUID())
                .metricCode(code)
                .metricName(code)
                .groupCode("quality")
                .groupName("Quality")
                .direction("block_gate".equals(code) ? MetricDirection.LOWER_IS_BETTER : MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(weight))
                .targetValue("block_gate".equals(code) ? BigDecimal.ZERO : BigDecimal.valueOf(90))
                .warnThreshold("block_gate".equals(code) ? BigDecimal.ZERO : BigDecimal.valueOf(80))
                .failThreshold("block_gate".equals(code) ? BigDecimal.ZERO : BigDecimal.valueOf(70))
                .aggregation("average")
                .scenarioTypes(List.of())
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(false)
                .hardGate(hardGate)
                .gateMode(gateMode)
                .hardGateAction(hardGateAction)
                .sortOrder(10)
                .build();
    }
}
