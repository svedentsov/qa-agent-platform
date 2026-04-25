package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScoringRuleResolverTest {

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    private ScoringRuleResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new ScoringRuleResolver(ruleRepository, metricDefinitionRepository, metricGroupRepository);
    }

    @Test
    void shouldResolveIncludedRulesWithCatalogMetadata() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();

        when(ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(versionId))
                .thenReturn(Flux.just(rule(ruleId, versionId, metricId, groupId)));
        when(metricDefinitionRepository.findAllById(anyMetricIds()))
                .thenReturn(Flux.just(metric(metricId, groupId)));
        when(metricGroupRepository.findAllById(anyMetricIds()))
                .thenReturn(Flux.just(group(groupId)));

        List<ScoringMetricRule> result = resolver.resolve(versionId).block();

        assertEquals(1, result.size());
        ScoringMetricRule resolved = result.getFirst();
        assertEquals(ruleId, resolved.ruleId());
        assertEquals("accuracy", resolved.metricCode());
        assertEquals("Accuracy", resolved.metricName());
        assertEquals("quality", resolved.groupCode());
        assertEquals("Quality", resolved.groupName());
        assertEquals(MetricDirection.HIGHER_IS_BETTER, resolved.direction());
        assertEquals(0, BigDecimal.valueOf(20).compareTo(resolved.weightPercent()));
    }

    @Test
    void shouldFailWhenMetricDefinitionIsMissing() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();

        when(ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(versionId))
                .thenReturn(Flux.just(rule(UUID.randomUUID(), versionId, metricId, groupId)));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.empty());
        when(metricGroupRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(group(groupId)));

        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(versionId).block());
    }

    private AgentOpsEvaluationModelMetricRule rule(UUID ruleId, UUID versionId, UUID metricId, UUID groupId) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(ruleId)
                .modelVersionId(versionId)
                .metricId(metricId)
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(20))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .hardGate(false)
                .included(true)
                .sortOrder(10)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID metricId, UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("accuracy")
                .name("Accuracy")
                .description("Correct answers")
                .groupId(groupId)
                .unit("ratio")
                .valueType("decimal")
                .direction("higher_is_better")
                .defaultAggregation("average")
                .sourceType("evaluation")
                .active(true)
                .build();
    }

    private AgentOpsMetricGroup group(UUID groupId) {
        return AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("quality")
                .name("Quality")
                .description("Quality metrics")
                .sortOrder(10)
                .build();
    }

    @SuppressWarnings("unchecked")
    private Iterable<UUID> anyMetricIds() {
        return any(Iterable.class);
    }
}
