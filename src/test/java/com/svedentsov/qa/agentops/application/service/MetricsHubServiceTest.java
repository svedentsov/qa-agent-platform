package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricsHubServiceTest {

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private ScoringRuleResolver scoringRuleResolver;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private AgentOpsRecommendationService recommendationService;

    @Mock
    private MetricsHubSnapshotService snapshotService;

    @Mock
    private EvaluationModelVersionResolver modelVersionResolver;

    private MetricsHubService service;

    @BeforeEach
    void setUp() {
        service = new MetricsHubService(
                scorecardRepository,
                scoringRuleResolver,
                scorecardService,
                recommendationService,
                snapshotService,
                modelVersionResolver
        );
    }

    @Test
    void shouldReturnNoDataHubWhenNoScorecardExists() {
        UUID versionId = UUID.randomUUID();
        when(modelVersionResolver.resolvePublished(versionId, null)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .build()));
        when(scorecardRepository.findLatest(eq(versionId), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(scoringRuleResolver.resolve(versionId)).thenReturn(Mono.just(List.of(rule("accuracy"))));
        when(recommendationService.getRecommendations(any(), any(), eq("open"), eq(5))).thenReturn(Flux.empty());
        when(snapshotService.findActual(eq(versionId), any(), any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(snapshotService.save(eq(versionId), any(), any(), any(), any(), any(), any(), any(), any(), eq(300))).thenReturn(Mono.empty());

        var response = service.getMetricsHub(versionId, null, null, null, null).block();

        assertEquals("no_data", response.scoreSummary().verdict());
        assertNull(response.scoreSummary().totalScore());
        assertFalse(response.scoreSummary().persistedScorecard());
        assertEquals(1, response.metrics().size());
        assertEquals("accuracy", response.metrics().getFirst().metricCode());
        assertEquals("no_data", response.metrics().getFirst().status());
        assertNull(response.metrics().getFirst().contribution());
    }

    private ScoringMetricRule rule(String code) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(UUID.randomUUID())
                .groupId(UUID.randomUUID())
                .metricCode(code)
                .metricName("Accuracy")
                .groupCode("quality")
                .groupName("Quality")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .sortOrder(1)
                .build();
    }
}
