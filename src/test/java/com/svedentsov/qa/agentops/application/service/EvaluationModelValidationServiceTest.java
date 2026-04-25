package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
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
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    private EvaluationModelValidationService service;

    @BeforeEach
    void setUp() {
        service = new EvaluationModelValidationService(versionRepository, ruleRepository, metricDefinitionRepository);
    }

    @Test
    void shouldValidateModelVersionWhenWeightsAndThresholdsAreCorrect() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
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
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(rule(metricId, 50)));
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric(metricId, "higher_is_better")));

        var response = service.validate(versionId).block();

        assertEquals("invalid", response.status());
        assertTrue(response.errors().stream().anyMatch(error -> error.contains("sum to 100.000%")));
    }

    private AgentOpsEvaluationModelMetricRule rule(UUID metricId, double weight) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .groupId(UUID.randomUUID())
                .weightPercent(BigDecimal.valueOf(weight))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .included(true)
                .sortOrder(1)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID metricId, String direction) {
        return AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("accuracy")
                .name("Accuracy")
                .groupId(UUID.randomUUID())
                .direction(direction)
                .build();
    }

    @SuppressWarnings("unchecked")
    private Iterable<UUID> anyMetricIds() {
        return any(Iterable.class);
    }
}
