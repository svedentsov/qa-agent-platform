package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class EvaluationModelQueryServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    private EvaluationModelQueryService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new EvaluationModelQueryService(
                modelRepository,
                versionRepository,
                groupRuleRepository,
                ruleRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                jsonService,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                new ScoringSettingsResolver(jsonService)
        );
    }

    @Test
    void shouldReturnRulesForExistingVersion() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.0.0")
                .status("draft")
                .build()));
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(
                AgentOpsEvaluationModelMetricRule.builder()
                        .id(ruleId)
                        .modelVersionId(versionId)
                        .metricId(metricId)
                        .groupId(groupId)
                        .weightPercent(BigDecimal.valueOf(100))
                        .targetValue(BigDecimal.valueOf(0.90))
                        .warnThreshold(BigDecimal.valueOf(0.80))
                        .failThreshold(BigDecimal.valueOf(0.60))
                        .aggregation("average")
                        .hardGate(true)
                        .included(true)
                        .sortOrder(1)
                        .build()
        ));
        when(metricDefinitionRepository.findAllById(anyMetricIds()))
                .thenReturn(Flux.just(AgentOpsMetricDefinition.builder()
                        .id(metricId)
                        .groupId(groupId)
                        .code("accuracy")
                        .name("Accuracy")
                        .description("Correct answers")
                        .unit("ratio")
                        .direction("higher_is_better")
                        .defaultAggregation("average")
                        .sourceType("evaluation")
                        .normalization("min_max")
                        .build()));
        when(metricGroupRepository.findAllById(anyMetricIds()))
                .thenReturn(Flux.just(AgentOpsMetricGroup.builder()
                        .id(groupId)
                        .code("quality")
                        .name("Quality")
                        .displayNameRu("Качество")
                        .color("#2563eb")
                        .icon("shield")
                        .build()));

        StepVerifier.create(service.getRules(versionId).collectList())
                .assertNext(rules -> {
                    assertEquals(1, rules.size());
                    assertEquals(ruleId, rules.getFirst().id());
                    assertEquals(metricId, rules.getFirst().metricId());
                    assertEquals("accuracy", rules.getFirst().metricCode());
                    assertEquals("Качество", rules.getFirst().groupName());
                    assertTrue(rules.getFirst().hardGate());
                    assertEquals(BigDecimal.valueOf(100), rules.getFirst().weightPercent());
                })
                .verifyComplete();
    }

    @Test
    void shouldFailBeforeReadingRulesWhenVersionDoesNotExist() {
        UUID versionId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.empty());

        StepVerifier.create(service.getRules(versionId).collectList())
                .expectError(IllegalArgumentException.class)
                .verify();

        verify(ruleRepository, never()).findByModelVersionIdOrderBySortOrderAsc(versionId);
    }

    @SuppressWarnings("unchecked")
    private Iterable<UUID> anyMetricIds() {
        return any(Iterable.class);
    }
}
