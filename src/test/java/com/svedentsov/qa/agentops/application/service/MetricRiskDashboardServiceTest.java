package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricThresholdProfileRepository;
import com.svedentsov.qa.agentops.domain.metricrelations.entity.AgentOpsMetricRelation;
import com.svedentsov.qa.agentops.domain.metricrelations.repository.AgentOpsMetricRelationRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository.MetricResultRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository.SourceSignalRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricRiskDashboardServiceTest {

    private static final Instant START = Instant.parse("2026-04-15T00:00:00Z");
    private static final Instant END = Instant.parse("2026-04-22T00:00:00Z");
    private static final Instant COMPARE_START = Instant.parse("2026-04-08T00:00:00Z");
    private static final Instant COMPARE_END = Instant.parse("2026-04-15T00:00:00Z");

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository groupRepository;

    @Mock
    private AgentOpsMetricThresholdProfileRepository thresholdProfileRepository;

    @Mock
    private AgentOpsMetricRelationRepository relationRepository;

    @Mock
    private MetricRiskDashboardReadRepository readRepository;

    @Mock
    private AgentOpsRecommendationService recommendationService;

    private AgentOpsJsonService jsonService;
    private MetricRiskDashboardService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new MetricRiskDashboardService(
                metricDefinitionRepository,
                groupRepository,
                thresholdProfileRepository,
                relationRepository,
                readRepository,
                recommendationService,
                jsonService
        );
        lenient().when(thresholdProfileRepository.findByMetricId(any())).thenReturn(Flux.empty());
    }

    @Test
    void shouldBuildRiskDashboardFromMetricResultsSignalsAndBaseline() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(groupId);
        AgentOpsMetricDefinition relatedMetric = relatedMetric(groupId, "citation_coverage", "Покрытие цитатами");
        AgentOpsMetricGroup group = AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("quality")
                .name("Quality")
                .displayNameRu("Качество")
                .build();
        AgentOpsMetricRelation relation = AgentOpsMetricRelation.builder()
                .id(UUID.randomUUID())
                .sourceMetricId(relatedMetric.getId())
                .targetMetricId(metric.getId())
                .relationType("quality")
                .influenceType("negative")
                .strength(new BigDecimal("0.9"))
                .critical(true)
                .active(true)
                .build();

        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric, relatedMetric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group));
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.just(relation));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "WARN", 0.12, 0.25, -3.0, "2026-04-21T10:00:00Z"),
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Способы оплаты", "PASS", 0.08, 0.25, -1.0, "2026-04-20T10:00:00Z"),
                metricRow(projectId, modelVersionId, "Аналитик", "L3", "account_management", "Account Management", "Профиль клиента", "PASS", 0.04, 0.25, 0.5, "2026-04-19T10:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "PASS", 0.04, 0.25, 0.0, "2026-04-14T10:00:00Z"),
                metricRow(projectId, modelVersionId, "Аналитик", "L3", "account_management", "Account Management", "Профиль клиента", "PASS", 0.03, 0.25, 0.0, "2026-04-13T10:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("citation_coverage"),
                eq(projectId),
                eq(modelVersionId),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "PASS", 0.72, 0.15, 2.0, "2026-04-21T10:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("citation_coverage"),
                eq(projectId),
                eq(modelVersionId),
                eq("support"),
                eq("L3"),
                eq("enterprise_faq"),
                eq("production"),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "PASS", 0.80, 0.15, 2.0, "2026-04-14T10:00:00Z")
        ));
        when(readRepository.findSourceSignals("hallucination_risk")).thenReturn(Flux.just(sourceSignal("hallucination_rate")));
        when(recommendationService.getMetricActions(projectId, metric.getId(), null, null, 20)).thenReturn(Flux.just(
                MetricRiskDashboardResponse.RecommendedActionDto.builder()
                        .code(UUID.randomUUID().toString())
                        .title("Проверить привязку к источникам")
                        .description("Рекомендация сохранена в agentops_recommendations.")
                        .priority("high")
                        .metricCode("hallucination_risk")
                        .build()
        ));

        StepVerifier.create(service.getDashboard(
                        "Hallucination-Risk",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        "support",
                        "L3",
                        "enterprise_faq",
                        "production",
                        2
                ))
                .assertNext(response -> {
                    assertEquals("hallucination_risk", response.headerMeta().metricCode());
                    assertTrue(response.headerMeta().baselineFound());
                    assertFalse(response.headerMeta().dataFreshness().isBlank());
                    assertEquals("Качество", response.summary().groupName());
                    assertEquals("warning", response.status());
                    assertEquals(0, response.summary().currentValue().compareTo(new BigDecimal("0.08")));
                    assertEquals("+4.5%", response.summary().formattedDelta());
                    assertEquals("degraded", response.summary().deltaDirection());
                    assertEquals(0, response.thresholds().target().compareTo(new BigDecimal("0.05")));
                    assertTrue(response.hardGate().passed());
                    assertEquals(3, response.trend().size());
                    assertFalse(response.distribution().buckets().isEmpty());
                    assertTrue(response.distribution().buckets().stream()
                            .allMatch(bucket -> bucket.drillDownParams().containsKey("metricCode")));
                    assertEquals("Клиентский бот", response.agentBreakdown().getFirst().name());
                    assertEquals("Клиентский бот", response.agentBreakdown().getFirst().drillDownParams().get("agentName"));
                    assertEquals("Enterprise FAQ", response.scenarioPackageBreakdown().getFirst().name());
                    assertEquals("enterprise_faq", response.scenarioPackageBreakdown().getFirst().drillDownParams().get("scenarioPackageCode"));
                    assertEquals(2, response.baselineComparison().size());
                    assertTrue(response.baselineComparison().stream()
                            .anyMatch(row -> "citation_coverage".equals(row.metricCode())));
                    assertEquals(2, response.latestRuns().size());
                    assertEquals("warning", response.latestRuns().getFirst().status());
                    assertEquals("Частично неподтвержденные данные", response.latestRuns().getFirst().comment());
                    assertTrue(response.latestRuns().getFirst().inspectorPath().contains("selectedMetricCode=hallucination_risk"));
                    assertEquals(1, response.sourceSignals().size());
                    assertEquals("hallucination_rate", response.sourceSignals().getFirst().code());
                    assertEquals("hallucination_rate", response.sourceSignals().getFirst().drillDownParams().get("selectedSignalCode"));
                    assertEquals("25%", response.scoreContribution().formattedWeightPercent());
                    assertEquals("citation_coverage", response.relatedMetrics().getFirst().metricCode());
                    assertEquals("degraded", response.relatedMetrics().getFirst().deltaDirection());
                    assertFalse(response.anomalies().isEmpty());
                    assertFalse(response.recommendedActions().isEmpty());
                    assertEquals(2, response.pageMeta().returnedLatestRuns());
                    assertEquals(3, response.pageMeta().totalMetricResults());
                })
                .verifyComplete();
    }

    @Test
    void shouldExposeCriticalBucketScenarioAnomalyWithoutSyntheticRecommendation() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(groupId);
        AgentOpsMetricGroup group = AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("quality")
                .name("Quality")
                .displayNameRu("Качество")
                .build();

        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group));
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "FAIL", 0.18, 0.25, -4.0, "2026-04-21T10:00:00Z"),
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Способы оплаты", "WARN", 0.11, 0.25, -2.0, "2026-04-20T10:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "PASS", 0.03, 0.25, 0.0, "2026-04-14T10:00:00Z")
        ));
        when(readRepository.findSourceSignals("hallucination_risk")).thenReturn(Flux.just(
                sourceSignal("source_attribution_score"),
                sourceSignal("factual_consistency_score")
        ));
        when(recommendationService.getMetricActions(projectId, metric.getId(), null, null, 20)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "hallucination_risk",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "5m",
                        20
                ))
                .assertNext(response -> {
                    MetricRiskDashboardResponse.DistributionBucketDto criticalBucket = response.distribution().buckets().stream()
                            .filter(bucket -> "above_critical".equals(bucket.code()))
                            .findFirst()
                            .orElseThrow();
                    assertEquals(1, criticalBucket.count());
                    assertEquals(1, criticalBucket.criticalRunCount());
                    assertEquals("true", criticalBucket.drillDownParams().get("criticalOnly"));
                    assertTrue(response.anomalies().stream()
                            .anyMatch(anomaly -> "scenario_package".equals(anomaly.segmentType())));
                    assertTrue(response.anomalies().stream()
                            .anyMatch(anomaly -> "critical_tail_runs".equals(anomaly.code())));
                    assertTrue(response.recommendedActions().isEmpty());
                    assertTrue(response.analysisPanel().recommendedActions().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldUseP95AggregationAndBuildLatencySpecificBlocksWithoutSyntheticRecommendations() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = latencyMetric(groupId);
        AgentOpsMetricGroup group = AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("performance")
                .name("Performance")
                .displayNameRu("Производительность")
                .build();

        when(metricDefinitionRepository.findByCode("p95_latency_sec")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group));
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(
                eq("p95_latency_sec"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 1.0, 1000, "2026-04-21T10:00:00Z"),
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 2.0, 2000, "2026-04-21T11:00:00Z"),
                latencyRow(projectId, modelVersionId, "DataAnalystAgent", "gpt-4o", 3.0, 3000, "2026-04-21T12:00:00Z"),
                latencyRow(projectId, modelVersionId, "DataAnalystAgent", "gpt-4o", 4.1, 4100, "2026-04-21T13:00:00Z"),
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 5.2, 5200, "2026-04-21T14:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("p95_latency_sec"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 2.2, 1200, "2026-04-14T10:00:00Z"),
                latencyRow(projectId, modelVersionId, "DataAnalystAgent", "gpt-4o", 2.5, 1300, "2026-04-14T11:00:00Z")
        ));
        when(readRepository.findSourceSignals("p95_latency_sec")).thenReturn(Flux.empty());
        when(recommendationService.getMetricActions(projectId, metric.getId(), null, null, 20)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "p95_latency_sec",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "5m",
                        20
                ))
                .assertNext(response -> {
                    assertEquals(0, response.summary().currentValue().compareTo(new BigDecimal("5.2")));
                    assertEquals("critical", response.status());
                    assertEquals("+108%", response.summary().formattedDeltaPercent());
                    assertEquals(8, response.distribution().buckets().size());
                    assertTrue(response.distribution().buckets().stream()
                            .anyMatch(bucket -> "latency_5_6s".equals(bucket.code()) && bucket.count() == 1));
                    assertFalse(response.modelBreakdown().isEmpty());
                    assertEquals("gpt-4o", response.modelBreakdown().getFirst().name());
                    assertEquals(5, response.tokenCorrelation().sampleSize());
                    assertTrue(response.tokenCorrelation().sufficientData());
                    assertEquals("spearman", response.tokenCorrelation().coefficientType());
                    assertFalse(response.analysisPanel().possibleCauses().isEmpty());
                    assertEquals("5m", response.headerMeta().granularity());
                    assertFalse(response.trend().isEmpty());
                    assertTrue(response.trend().stream().allMatch(point -> point.sampleCount() > 0));
                    assertTrue(response.recommendedActions().isEmpty());
                    assertTrue(response.analysisPanel().recommendedActions().isEmpty());
                    assertEquals("gpt-4o", response.latestRuns().getFirst().modelName());
                    assertEquals(5200, response.latestRuns().getFirst().totalTokens());
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterDashboardRowsByModelName() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = latencyMetric(groupId);
        AgentOpsMetricGroup group = AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("performance")
                .name("Performance")
                .displayNameRu("Производительность")
                .build();

        when(metricDefinitionRepository.findByCode("p95_latency_sec")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group));
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(
                eq("p95_latency_sec"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 4.2, 4200, "2026-04-21T10:00:00Z"),
                latencyRow(projectId, modelVersionId, "SupportAgent", "gpt-4o", 5.1, 5100, "2026-04-21T11:00:00Z"),
                latencyRow(projectId, modelVersionId, "DataAnalystAgent", "claude-3-5-sonnet", 6.8, 6800, "2026-04-21T12:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("p95_latency_sec"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                latencyRow(projectId, modelVersionId, "ResearchAgent", "gpt-4o", 3.2, 3200, "2026-04-14T10:00:00Z"),
                latencyRow(projectId, modelVersionId, "DataAnalystAgent", "claude-3-5-sonnet", 3.7, 3700, "2026-04-14T11:00:00Z")
        ));
        when(readRepository.findSourceSignals("p95_latency_sec")).thenReturn(Flux.empty());
        when(recommendationService.getMetricActions(projectId, metric.getId(), null, null, 20)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "p95_latency_sec",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        null,
                        "gpt-4o",
                        20
                ))
                .assertNext(response -> {
                    assertEquals(0, response.summary().currentValue().compareTo(new BigDecimal("5.1")));
                    assertEquals(2, response.pageMeta().totalMetricResults());
                    assertEquals(1, response.modelBreakdown().size());
                    assertEquals("gpt-4o", response.modelBreakdown().getFirst().name());
                    assertTrue(response.latestRuns().stream().allMatch(run -> "gpt-4o".equals(run.modelName())));
                    assertTrue(response.tokenCorrelation().points().stream().allMatch(point -> "gpt-4o".equals(point.modelName())));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnFilteredRunsForCriticalBucketDrillDown() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(groupId);
        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Возврат оплаты", "FAIL", 0.18, 0.25, -4.0, "2026-04-21T10:00:00Z"),
                metricRow(projectId, modelVersionId, "Клиентский бот", "L3", "enterprise_faq", "Enterprise FAQ", "Способы оплаты", "WARN", 0.11, 0.25, -2.0, "2026-04-20T10:00:00Z")
        ));

        StepVerifier.create(service.getDashboardRuns(
                        "hallucination_risk",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        null,
                        null,
                        null,
                        null,
                        new BigDecimal("0.15"),
                        null,
                        false,
                        true,
                        true,
                        50
                ))
                .assertNext(runs -> {
                    assertEquals(1, runs.size());
                    assertEquals(0, runs.getFirst().metricValue().compareTo(new BigDecimal("0.18")));
                    assertTrue(runs.getFirst().inspectorPath().contains("selectedMetricCode=hallucination_risk"));
                })
                .verifyComplete();
    }

    @Test
    void shouldUsePreviousPeriodFallbackAndReturnNoDataWhenMetricResultsAreEmpty() {
        UUID groupId = UUID.randomUUID();
        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric(groupId)));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(any(), any(), any(), any(), any(), any(), any(), any(), any(), eq(10_000)))
                .thenReturn(Flux.empty());
        when(readRepository.findSourceSignals("hallucination_risk")).thenReturn(Flux.empty());
        when(recommendationService.getMetricActions(any(), any(), any(), eq(null), eq(20))).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "hallucination_risk",
                        null,
                        null,
                        START,
                        END,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        20
                ))
                .assertNext(response -> {
                    assertFalse(response.headerMeta().baselineFound());
                    assertEquals(COMPARE_START, response.headerMeta().compareStart());
                    assertEquals(START, response.headerMeta().compareEnd());
                    assertEquals("нет данных", response.headerMeta().dataFreshness());
                    assertEquals("no_data", response.status());
                    assertTrue(response.latestRuns().isEmpty());
                    assertEquals(0, response.pageMeta().totalMetricResults());
                })
                .verifyComplete();
    }

    @Test
    void shouldGroupWeeklyTrendIntoUtcMondayBuckets() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(groupId);

        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                metricRow(projectId, modelVersionId, "QualityAgent", "L3", "push", "Push", "A", "PASS", 0.10, 0.25, 0.0, "2026-04-15T10:00:00Z"),
                metricRow(projectId, modelVersionId, "QualityAgent", "L3", "push", "Push", "B", "WARN", 0.20, 0.25, 0.0, "2026-04-19T23:59:00Z"),
                metricRow(projectId, modelVersionId, "QualityAgent", "L3", "push", "Push", "C", "FAIL", 0.30, 0.25, 0.0, "2026-04-20T00:01:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.empty());
        when(readRepository.findSourceSignals("hallucination_risk")).thenReturn(Flux.empty());
        when(recommendationService.getMetricActions(projectId, metric.getId(), null, null, 20))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "hallucination_risk",
                        projectId,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "week",
                        20
                ))
                .assertNext(response -> {
                    assertEquals("1w", response.headerMeta().granularity());
                    assertEquals(2, response.trend().size());
                    assertEquals(
                            OffsetDateTime.parse("2026-04-13T00:00:00Z"),
                            response.trend().getFirst().timestamp()
                    );
                    assertEquals(2, response.trend().getFirst().sampleCount());
                    assertEquals(
                            OffsetDateTime.parse("2026-04-20T00:00:00Z"),
                            response.trend().get(1).timestamp()
                    );
                    assertEquals(1, response.trend().get(1).sampleCount());
                    assertEquals(
                            "2026-04-20T00:00:00Z",
                            response.trend().getFirst().drillDownParams().get("end")
                    );
                    assertEquals("1w", response.trend().getFirst().drillDownParams().get("granularity"));
                })
                .verifyComplete();
    }

    @Test
    void shouldSeparateCalculationAttemptsFromMeasuredValues() {
        UUID groupId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(groupId);
        String missingReason = "Metric formula operands are missing or the expression is unsupported";

        when(metricDefinitionRepository.findByCode("hallucination_risk")).thenReturn(Mono.just(metric));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(relationRepository.findActiveOrdered()).thenReturn(Flux.empty());
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(null),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-22T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                missingMetricRow(modelVersionId, "support-agent", missingReason, "2026-04-21T10:00:00Z"),
                missingMetricRow(modelVersionId, "quality-agent", missingReason, "2026-04-20T10:00:00Z")
        ));
        when(readRepository.findMetricResults(
                eq("hallucination_risk"),
                eq(null),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq(OffsetDateTime.parse("2026-04-08T00:00:00Z")),
                eq(OffsetDateTime.parse("2026-04-15T00:00:00Z")),
                eq(10_000)
        )).thenReturn(Flux.just(
                missingMetricRow(modelVersionId, "support-agent", missingReason, "2026-04-14T10:00:00Z")
        ));
        when(readRepository.findSourceSignals("hallucination_risk")).thenReturn(Flux.empty());
        when(recommendationService.getMetricActions(null, metric.getId(), null, null, 20)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(
                        "hallucination_risk",
                        null,
                        modelVersionId,
                        START,
                        END,
                        COMPARE_START,
                        COMPARE_END,
                        null,
                        null,
                        null,
                        null,
                        20
                ))
                .assertNext(response -> {
                    assertEquals("no_data", response.status());
                    assertEquals(0, response.dataQuality().currentSamples());
                    assertEquals(2, response.dataQuality().currentAttempts());
                    assertEquals(2, response.dataQuality().missingCurrentValues());
                    assertEquals(1, response.dataQuality().baselineAttempts());
                    assertEquals(1, response.dataQuality().missingBaselineValues());
                    assertEquals(1, response.dataQuality().collectionIssues().size());
                    assertEquals(missingReason, response.dataQuality().collectionIssues().getFirst().reason());
                    assertEquals(2, response.dataQuality().collectionIssues().getFirst().count());
                    assertEquals(
                            OffsetDateTime.parse("2026-04-21T10:01:00Z"),
                            response.dataQuality().latestAttemptAt()
                    );
                    assertEquals(2, response.latestRuns().size());
                    assertTrue(response.latestRuns().stream().allMatch(run -> "no_data".equals(run.status())));
                    assertTrue(response.latestRuns().stream().allMatch(run -> missingReason.equals(run.comment())));
                    assertTrue(response.distribution().buckets().isEmpty());
                    assertFalse(response.hardGate().evaluated());
                    assertFalse(response.hardGate().passed());
                    assertEquals(0, response.pageMeta().totalMetricResults());
                    assertEquals(2, response.pageMeta().totalMetricAttempts());
                    assertEquals(1, response.pageMeta().totalBaselineAttempts());
                })
                .verifyComplete();
    }

    private AgentOpsMetricDefinition metric(UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code("hallucination_risk")
                .name("Риск галлюцинаций")
                .description("Доля неподтвержденных или фактически ошибочных утверждений.")
                .whatMeasures("Неподтвержденные утверждения в ответах агента.")
                .groupId(groupId)
                .unit("ratio")
                .valueType("decimal")
                .direction("lower_is_better")
                .defaultAggregation("average")
                .sourceType("evaluation")
                .signalSource("LLM-судья, fact-check, RAG grounding")
                .formula("unsupported_claims / total_claims")
                .formulaConfig(jsonService.toJson(Map.of("expression", "unsupported_claims / total_claims")))
                .normalization("min_max_inverse")
                .passThreshold(new BigDecimal("0.05"))
                .warnThreshold(new BigDecimal("0.10"))
                .failThreshold(new BigDecimal("0.15"))
                .defaultHardGate(true)
                .owner("ml-quality@example.com")
                .profiles(jsonService.toJson(List.of("support", "finance")))
                .build();
    }

    private AgentOpsMetricDefinition latencyMetric(UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code("p95_latency_sec")
                .name("Задержка p95")
                .description("95-й перцентиль времени ответа агента.")
                .whatMeasures("Хвостовую задержку пользовательского или системного сценария.")
                .groupId(groupId)
                .unit("sec")
                .valueType("decimal")
                .direction("lower_is_better")
                .defaultAggregation("p95")
                .sourceType("telemetry")
                .signalSource("APM, execution history, tracing")
                .formula("percentile(latency_sec, 95)")
                .formulaConfig(jsonService.toJson(Map.of("expression", "percentile(latency_sec, 95)")))
                .normalization("log_inverse")
                .passThreshold(new BigDecimal("3.0"))
                .warnThreshold(new BigDecimal("3.5"))
                .failThreshold(new BigDecimal("5.0"))
                .defaultHardGate(true)
                .owner("ops@example.com")
                .profiles(jsonService.toJson(List.of("prod-quality")))
                .build();
    }

    private AgentOpsMetricDefinition relatedMetric(UUID groupId, String code, String name) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .groupId(groupId)
                .unit("ratio")
                .valueType("decimal")
                .direction("higher_is_better")
                .defaultAggregation("average")
                .sourceType("rag")
                .passThreshold(new BigDecimal("0.80"))
                .warnThreshold(new BigDecimal("0.60"))
                .failThreshold(new BigDecimal("0.40"))
                .build();
    }

    private MetricResultRow metricRow(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String scenarioPackageName,
            String scenarioName,
            String status,
            double rawValue,
            double weightPercent,
            double contribution,
            String startedAt
    ) {
        OffsetDateTime timestamp = OffsetDateTime.parse(startedAt);
        return new MetricResultRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                modelVersionId,
                projectId,
                UUID.randomUUID(),
                agentName,
                agentLevel,
                "hallucination_risk",
                "Риск галлюцинаций",
                "quality",
                "Качество",
                BigDecimal.valueOf(rawValue),
                BigDecimal.valueOf(100 - rawValue * 100),
                BigDecimal.valueOf(weightPercent),
                BigDecimal.valueOf(contribution),
                status,
                false,
                "evaluation",
                new BigDecimal("0.95"),
                null,
                Json.of("{\"comment\":\"Частично неподтвержденные данные\"}"),
                timestamp.minusHours(1),
                timestamp,
                timestamp.plusMinutes(5),
                timestamp,
                status,
                "production",
                scenarioPackageCode,
                scenarioPackageName,
                scenarioName,
                "gpt-4o",
                1200,
                800,
                400,
                Json.of("{}"),
                Json.of("{}")
        );
    }

    private MetricResultRow latencyRow(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String modelName,
            double rawValue,
            int totalTokens,
            String startedAt
    ) {
        OffsetDateTime timestamp = OffsetDateTime.parse(startedAt);
        return new MetricResultRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                modelVersionId,
                projectId,
                UUID.randomUUID(),
                agentName,
                "L4",
                "p95_latency_sec",
                "Задержка p95",
                "performance",
                "Производительность",
                BigDecimal.valueOf(rawValue),
                BigDecimal.valueOf(100 - rawValue * 10),
                BigDecimal.valueOf(20),
                BigDecimal.valueOf(-rawValue),
                rawValue > 5.0 ? "FAIL" : rawValue >= 3.5 ? "WARN" : "PASS",
                false,
                "telemetry",
                new BigDecimal("0.98"),
                null,
                Json.of("{}"),
                timestamp.minusMinutes(10),
                timestamp,
                timestamp.plusMinutes(1),
                timestamp,
                rawValue > 5.0 ? "FAIL" : "PASS",
                "production",
                "latency_suite",
                "Latency Suite",
                "Latency Scenario",
                modelName,
                totalTokens,
                Math.round(totalTokens * 0.7f),
                Math.round(totalTokens * 0.3f),
                Json.of("{}"),
                Json.of("{}")
        );
    }

    private MetricResultRow missingMetricRow(
            UUID modelVersionId,
            String agentName,
            String missingReason,
            String startedAt
    ) {
        OffsetDateTime timestamp = OffsetDateTime.parse(startedAt);
        return new MetricResultRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                modelVersionId,
                null,
                UUID.randomUUID(),
                agentName,
                "L3",
                "hallucination_risk",
                "Риск галлюцинаций",
                "quality",
                "Качество",
                null,
                null,
                null,
                null,
                "no_data",
                false,
                "run_signal_derivation",
                null,
                missingReason,
                Json.of("{\"source\":\"agent_execution_history\"}"),
                timestamp.minusMinutes(5),
                timestamp,
                timestamp.plusMinutes(1),
                timestamp,
                "no_data",
                "production",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Json.of("{}"),
                Json.of("{}")
        );
    }

    private SourceSignalRow sourceSignal(String code) {
        return new SourceSignalRow(
                UUID.randomUUID(),
                code,
                "Hallucination Rate",
                "metric",
                "fact_checker",
                "Fact Checker",
                "evaluation",
                "ml-quality@example.com",
                "primary",
                new BigDecimal("0.98"),
                "healthy",
                300L,
                new BigDecimal("0.01"),
                OffsetDateTime.parse("2026-04-22T10:00:00Z")
        );
    }
}
