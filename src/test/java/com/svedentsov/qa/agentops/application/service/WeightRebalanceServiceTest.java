package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.WeightRebalanceRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class WeightRebalanceServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private EvaluationModelValidationService validationService;

    @Mock
    private ModelValidationRunService validationRunService;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private MetricsHubSnapshotService metricsHubSnapshotService;

    private WeightRebalanceService service;

    @BeforeEach
    void setUp() {
        service = new WeightRebalanceService(
                versionRepository,
                ruleRepository,
                groupRuleRepository,
                validationService,
                validationRunService,
                auditService,
                metricsHubSnapshotService,
                authenticatedActorResolver()
        );
    }

    @Test
    void shouldRebalanceMetricWeightsProportionally() {
        UUID versionId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule first = rule(20, "FULL");
        AgentOpsEvaluationModelMetricRule second = rule(30, "FULL");
        stubDraftVersion(versionId);
        stubPostUpdate(versionId, List.of(first, second));

        EvaluationModelValidationResponse response = service.rebalance(versionId, WeightRebalanceRequest.builder()
                .scope("metric_rules")
                .strategy("proportional")
                .updatedBy("qa-owner")
                .build()).block();

        assertEquals("valid", response.status());
        assertEquals(0, BigDecimal.valueOf(40).setScale(3, RoundingMode.HALF_UP).compareTo(first.getWeightPercent()));
        assertEquals(0, BigDecimal.valueOf(60).setScale(3, RoundingMode.HALF_UP).compareTo(second.getWeightPercent()));
        verify(auditService).record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("rebalance_weights"), eq(ACTOR_ID), anyMap());
    }

    @Test
    void shouldRebalanceMetricWeightsEquallyAndFixRoundingDrift() {
        UUID versionId = UUID.randomUUID();
        List<AgentOpsEvaluationModelMetricRule> rules = List.of(rule(1, "FULL"), rule(1, "FULL"), rule(1, "FULL"));
        stubDraftVersion(versionId);
        stubPostUpdate(versionId, rules);

        service.rebalance(versionId, WeightRebalanceRequest.builder()
                .scope("metric_rules")
                .strategy("equal")
                .build()).block();

        BigDecimal total = rules.stream()
                .map(AgentOpsEvaluationModelMetricRule::getWeightPercent)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);
        assertEquals(0, BigDecimal.valueOf(100).setScale(3, RoundingMode.HALF_UP).compareTo(total));
        assertEquals(0, BigDecimal.valueOf(33.334).compareTo(rules.get(2).getWeightPercent()));
    }

    @Test
    void shouldExcludeObservabilityOnlyRules() {
        UUID versionId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule scoringRule = rule(25, "FULL");
        AgentOpsEvaluationModelMetricRule observabilityRule = rule(75, "OBSERVABILITY_ONLY");
        stubDraftVersion(versionId);
        stubPostUpdate(versionId, List.of(scoringRule, observabilityRule));

        service.rebalance(versionId, WeightRebalanceRequest.builder()
                .scope("metric_rules")
                .strategy("proportional")
                .build()).block();

        assertEquals(0, BigDecimal.valueOf(100).setScale(3, RoundingMode.HALF_UP).compareTo(scoringRule.getWeightPercent()));
        assertEquals(0, BigDecimal.valueOf(75).compareTo(observabilityRule.getWeightPercent()));
    }

    @Test
    void shouldRejectPublishedVersion() {
        UUID versionId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .status("published")
                .build()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                service.rebalance(versionId, WeightRebalanceRequest.builder().scope("metric_rules").build()).block());

        assertEquals("Published evaluation model versions cannot be rebalanced", error.getMessage());
        verify(ruleRepository, never()).saveAll(any(Iterable.class));
    }

    private void stubDraftVersion(UUID versionId) {
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .status("draft")
                .build()));
    }

    private void stubPostUpdate(UUID versionId, List<AgentOpsEvaluationModelMetricRule> rules) {
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.fromIterable(rules));
        when(ruleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> Flux.fromIterable(invocation.getArgument(0)));
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100).setScale(3, RoundingMode.HALF_UP))
                .errors(List.of())
                .warnings(List.of())
                .build();
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(validationRunService.recordValidation(eq(validation), any())).thenReturn(Mono.empty());
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("rebalance_weights"), any(), any(Map.class)))
                .thenReturn(Mono.empty());
        when(metricsHubSnapshotService.invalidateAll()).thenReturn(Mono.just(1));
    }

    private AgentOpsEvaluationModelMetricRule rule(double weight, String impactMode) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(UUID.randomUUID())
                .weightPercent(BigDecimal.valueOf(weight))
                .impactMode(impactMode)
                .impactWeightFactor(BigDecimal.ONE)
                .included(true)
                .build();
    }
}
