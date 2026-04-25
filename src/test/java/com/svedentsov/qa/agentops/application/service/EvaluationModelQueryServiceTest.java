package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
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

@ExtendWith(MockitoExtension.class)
class EvaluationModelQueryServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    private EvaluationModelQueryService service;

    @BeforeEach
    void setUp() {
        service = new EvaluationModelQueryService(modelRepository, versionRepository, ruleRepository);
    }

    @Test
    void shouldReturnRulesForExistingVersion() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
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
                        .groupId(UUID.randomUUID())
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

        StepVerifier.create(service.getRules(versionId).collectList())
                .assertNext(rules -> {
                    assertEquals(1, rules.size());
                    assertEquals(ruleId, rules.getFirst().id());
                    assertEquals(metricId, rules.getFirst().metricId());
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
}
