package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelValidationServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    private EvaluationModelValidationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new EvaluationModelValidationService(versionRepository, groupRuleRepository, ruleRepository, metricDefinitionRepository, jsonService);
    }

    @Test
    void shouldValidateModelVersionWhenWeightsAndThresholdsAreCorrect() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule(metricId, 100)));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("valid", response.status());
        assertEquals(0, BigDecimal.valueOf(100).setScale(3).compareTo(response.totalWeightPercent()));
        assertTrue(response.errors().isEmpty());
    }

    @Test
    void shouldReportInvalidWeightSum() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule(metricId, 50)));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("должна быть 100.000%")));
    }

    @Test
    void shouldValidateGroupWeightAndMetricWeightsInsideGroup() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(groupRule(groupId, 100)));
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule(metricId, groupId, 100)));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, groupId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("valid", response.status());
        assertEquals(0, BigDecimal.valueOf(100).setScale(3).compareTo(response.totalWeightPercent()));
        assertTrue(response.errors().isEmpty());
    }

    @Test
    void shouldValidateWeightSumOnlyForScoreAffectingRules() {
        UUID versionId = UUID.randomUUID();
        UUID scoringMetricId = UUID.randomUUID();
        UUID observableMetricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule observableRule = rule(observableMetricId, 20);
        observableRule.setImpactMode("OBSERVABILITY_ONLY");

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId))
                .thenReturn(Flux.just(rule(scoringMetricId, 100), observableRule));
        when(metricDefinitionRepository.findAllById(anyMetricIds()))
                .thenReturn(Flux.just(metric(scoringMetricId, "higher_is_better"), metric(observableMetricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("valid", response.status());
        assertEquals(0, BigDecimal.valueOf(100).setScale(3).compareTo(response.totalWeightPercent()));
        assertTrue(response.warnings().stream().anyMatch(warning -> warning.contains("только для наблюдения")));
    }

    @Test
    void shouldRejectUnsupportedImpactMode() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule rule = rule(metricId, 100);
        rule.setImpactMode("mystery");

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("неподдерживаемый режим влияния")));
    }

    @Test
    void shouldRejectInvalidImpactWeightFactor() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule rule = rule(metricId, 100);
        rule.setImpactMode("PARTIAL");
        rule.setImpactWeightFactor(BigDecimal.valueOf(1.2));

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("должен быть в диапазоне 0..1")));
    }

    @Test
    void shouldRejectDisabledRequiredMetric() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule rule = rule(metricId, 100);
        rule.setRequired(true);
        rule.setIncluded(false);

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.empty());

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("Обязательная метрика")));
    }

    @Test
    void shouldRejectUnsupportedHardGateActionAndSeverity() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelMetricRule rule = rule(metricId, 100);
        rule.setHardGate(true);
        rule.setHardGateAction("quarantine");
        rule.setSeverity("urgent");

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.empty());
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("неподдерживаемое действие hard gate")));
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("неподдерживаемая критичность hard gate")));
    }

    private AgentOpsEvaluationModelMetricRule rule(UUID metricId, double weight) {
        return rule(metricId, UUID.randomUUID(), weight);
    }

    private AgentOpsEvaluationModelMetricRule rule(UUID metricId, UUID groupId, double weight) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(weight))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .included(true)
                .sortOrder(1)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID metricId, String direction) {
        return metric(metricId, UUID.randomUUID(), direction);
    }

    private AgentOpsMetricDefinition metric(UUID metricId, UUID groupId, String direction) {
        return AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("accuracy")
                .name("Accuracy")
                .groupId(groupId)
                .direction(direction)
                .build();
    }

    private AgentOpsEvaluationModelGroupRule groupRule(UUID groupId, double weight) {
        return AgentOpsEvaluationModelGroupRule.builder()
                .id(UUID.randomUUID())
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(weight))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.ONE)
                .warnThreshold(BigDecimal.valueOf(0.8))
                .failThreshold(BigDecimal.valueOf(0.6))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .included(true)
                .sortOrder(1)
                .build();
    }

    @SuppressWarnings("unchecked")
    private Iterable<UUID> anyMetricIds() {
        return any(Iterable.class);
    }
}
