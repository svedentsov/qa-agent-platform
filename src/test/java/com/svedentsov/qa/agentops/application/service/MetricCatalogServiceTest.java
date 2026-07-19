package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.MetricDefinitionUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricGroupUpsertRequest;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationDomainRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricProfileLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricScenario;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricSourceLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricThresholdProfile;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDomainLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricProfileLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricScenarioRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricThresholdProfileRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class MetricCatalogServiceTest {

    @Mock
    private AgentOpsMetricGroupRepository groupRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private AgentOpsMetricScenarioRepository scenarioRepository;

    @Mock
    private AgentOpsMetricSourceLinkRepository sourceLinkRepository;

    @Mock
    private AgentOpsMetricDomainLinkRepository domainLinkRepository;

    @Mock
    private AgentOpsMetricProfileLinkRepository profileLinkRepository;

    @Mock
    private AgentOpsMetricThresholdProfileRepository thresholdProfileRepository;

    @Mock
    private AgentOpsSignalSourceRepository signalSourceRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository metricRuleRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository modelVersionRepository;

    @Mock
    private AgentOpsEvaluationDomainRepository domainRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private MetricCatalogService service;

    @BeforeEach
    void setUp() {
        lenient().when(scorecardRepository.findAllById(any(Iterable.class))).thenReturn(Flux.empty());
        lenient().when(metricRuleRepository.findByMetricId(any())).thenReturn(Flux.empty());
        lenient().when(modelVersionRepository.findAllById(any(Iterable.class))).thenReturn(Flux.empty());
        lenient().when(domainRepository.findAllOrdered()).thenReturn(Flux.empty());
        lenient().when(metricResultRepository.countByMetricCode(any())).thenReturn(Mono.just(0L));
        lenient().when(metricResultRepository.countDistinctScorecardsByMetricCode(any())).thenReturn(Mono.just(0L));
        service = new MetricCatalogService(
                groupRepository,
                metricDefinitionRepository,
                metricResultRepository,
                scenarioRepository,
                sourceLinkRepository,
                domainLinkRepository,
                profileLinkRepository,
                thresholdProfileRepository,
                signalSourceRepository,
                scorecardRepository,
                runReadModelRepository,
                metricRuleRepository,
                modelVersionRepository,
                domainRepository,
                auditService,
                authenticatedActorResolver(),
                new AgentOpsJsonService(new ObjectMapper())
        );
    }

    @Test
    void shouldMapGroupsInRepositoryOrder() {
        UUID qualityId = UUID.randomUUID();
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(
                group(qualityId, "quality", "Quality", 10),
                group(UUID.randomUUID(), "safety", "Safety", 20)
        ));

        StepVerifier.create(service.getGroups().collectList())
                .assertNext(groups -> {
                    assertEquals(2, groups.size());
                    assertEquals(qualityId, groups.getFirst().id());
                    assertEquals("quality", groups.getFirst().code());
                    assertEquals(10, groups.getFirst().sortOrder());
                })
                .verifyComplete();
    }

    @Test
    void shouldSearchMetricsWithFacetsAndGroupCounts() {
        UUID groupId = UUID.randomUUID();
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                metric(UUID.randomUUID(), groupId, "accuracy", true),
                metric(UUID.randomUUID(), groupId, "clarity", true)
        ));

        StepVerifier.create(service.searchMetrics("acc", null, "quality", "active", null, null, null, 0, 25, "name"))
                .assertNext(catalog -> {
                    assertEquals(1, catalog.items().size());
                    assertEquals("accuracy", catalog.items().getFirst().code());
                    assertEquals(2, catalog.groups().getFirst().metricCount());
                    assertEquals(1, catalog.pageMeta().returned());
                    assertEquals(1, catalog.pageMeta().total());
                    assertTrue(catalog.facets().statuses().stream().anyMatch(facet -> "active".equals(facet.value())));
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterSeedMetricExamplesAndKeepCuratedExamples() {
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(UUID.randomUUID(), groupId, "accuracy", true);
        metric.setExamples(Json.of("""
                [
                  {"request":"Sample evaluation request for accuracy","score":0.9},
                  {"request":"Проверить показатель «Accuracy» для выбранного агента","score":0.9},
                  {"request":"Проверить ответ на реальном наборе","score":0.84}
                ]
                """));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(metric));

        StepVerifier.create(service.searchMetrics(null, null, null, null, null, null, null, 0, 25, "name"))
                .assertNext(catalog -> {
                    assertEquals(1, catalog.items().getFirst().examples().size());
                    assertEquals("Проверить ответ на реальном наборе", catalog.items().getFirst().examples().getFirst().get("request"));
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterGeneratedExamplesFromKnownSeedMigrations() {
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(UUID.randomUUID(), groupId, "support_resolution_rate", true);
        metric.setChangedBy("agentops-what-if-profile-seed");
        metric.setExamples(Json.of("""
                [
                  {"name":"Support Resolution Rate","expectedSignal":"resolution_count / tickets"},
                  {"name":"Support Resolution Rate","request":"Оценить диалог поддержки по метрике Support Resolution Rate","expectedSignal":"resolution_count / tickets","score":0.8}
                ]
                """));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(metric));

        StepVerifier.create(service.searchMetrics(null, null, null, null, null, null, null, 0, 25, "name"))
                .assertNext(catalog -> assertTrue(catalog.items().getFirst().examples().isEmpty()))
                .verifyComplete();
    }

    @Test
    void shouldFilterFutureSeedAndDemoMetricExamples() {
        UUID groupId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = metric(UUID.randomUUID(), groupId, "latency_quality", true);
        metric.setChangedBy("agentops-new-profile-seed");
        metric.setExamples(Json.of("""
                [
                  {"name":"Demo latency quality","request":"Demo placeholder example for latency_quality","score":0.7},
                  {"name":"Latency Quality","request":"Example metric request for migration smoke","expected":"ok"},
                  {"request":"Реальный прогон run-42 с p95 latency из production trace","score":0.82}
                ]
                """));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(metric));

        StepVerifier.create(service.searchMetrics(null, null, null, null, null, null, null, 0, 25, "name"))
                .assertNext(catalog -> {
                    assertEquals(1, catalog.items().getFirst().examples().size());
                    assertEquals("Реальный прогон run-42 с p95 latency из production trace", catalog.items().getFirst().examples().getFirst().get("request"));
                })
                .verifyComplete();
    }

    @Test
    void shouldSortMetricsByGroupSortOrderWhenGroupSortIsRequested() {
        UUID qualityId = UUID.randomUUID();
        UUID businessId = UUID.randomUUID();
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(
                group(qualityId, "quality", "Quality", 10),
                group(businessId, "business_value", "Business Value", 160)
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                metric(UUID.randomUUID(), businessId, "automation_roi", true),
                metric(UUID.randomUUID(), qualityId, "accuracy", true)
        ));

        StepVerifier.create(service.searchMetrics(null, null, "all", "active", null, null, "all", 0, 25, "group"))
                .assertNext(catalog -> {
                    assertEquals(2, catalog.items().size());
                    assertEquals("accuracy", catalog.items().getFirst().code());
                    assertEquals("automation_roi", catalog.items().get(1).code());
                })
                .verifyComplete();
    }

    @Test
    void shouldMapActiveMetricsWithGroupMetadata() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        when(groupRepository.findAll()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findByGroupIdAndActiveTrueOrderByCodeAsc(groupId)).thenReturn(Flux.just(
                metric(metricId, groupId, "accuracy", true)
        ));

        StepVerifier.create(service.getMetrics(groupId).collectList())
                .assertNext(metrics -> {
                    assertEquals(1, metrics.size());
                    var metric = metrics.getFirst();
                    assertEquals(metricId, metric.id());
                    assertEquals("accuracy", metric.code());
                    assertEquals("quality", metric.groupCode());
                    assertEquals("Quality", metric.groupName());
                    assertTrue(metric.active());
                })
                .verifyComplete();
    }

    @Test
    void shouldCreateMetricGroupWithNormalizedCodeAndAudit() {
        when(groupRepository.findByCode("data_quality")).thenReturn(Mono.empty());
        when(groupRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsMetricGroup group = invocation.getArgument(0);
            group.setId(UUID.randomUUID());
            return Mono.just(group);
        });
        when(metricDefinitionRepository.findByGroupIdOrderByCodeAsc(any())).thenReturn(Flux.empty());
        when(auditService.record(eq(null), eq("metric_group"), any(), eq("create"), eq(ACTOR_ID), anyMap()))
                .thenReturn(Mono.empty());

        MetricGroupUpsertRequest request = new MetricGroupUpsertRequest(
                "Data Quality",
                "Data Quality",
                "Качество данных",
                "Data Quality",
                "Data metrics",
                null,
                140,
                "#0f766e",
                "Database",
                true,
                BigDecimal.ONE,
                "tester"
        );

        StepVerifier.create(service.createGroup(request))
                .assertNext(group -> {
                    assertEquals("data_quality", group.code());
                    assertEquals("Data Quality", group.name());
                    assertEquals(0, group.metricCount());
                    assertTrue(group.active());
                })
                .verifyComplete();
    }

    @Test
    void shouldRejectInvalidMetricThresholdOrder() {
        MetricDefinitionUpsertRequest request = metricRequest("latency", "quality", "lower_is_better", "active",
                BigDecimal.valueOf(0.8), BigDecimal.valueOf(0.6), BigDecimal.valueOf(0.4));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.createMetric(request));
        assertTrue(error.getMessage().contains("Thresholds"));
    }

    @Test
    void shouldReturnMetricDetailWithLinkTables() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        when(groupRepository.findAll()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findById(metricId)).thenReturn(Mono.just(metric(metricId, groupId, "accuracy", true)));
        when(metricResultRepository.findRecentByMetricCode("accuracy", 14)).thenReturn(Flux.empty());
        when(auditService.getAuditEvents("metric_definition", metricId, 10)).thenReturn(Flux.empty());
        when(scenarioRepository.findByMetricId(metricId)).thenReturn(Flux.just(AgentOpsMetricScenario.builder()
                .id(UUID.randomUUID())
                .metricId(metricId)
                .code("happy_path")
                .name("Happy path")
                .inputExample(Json.of("{\"request\":\"hello\"}"))
                .expectedOutput(Json.of("{\"answer\":\"world\"}"))
                .sampleScore(BigDecimal.valueOf(0.97))
                .sortOrder(1)
                .build()));
        when(sourceLinkRepository.findByMetricId(metricId)).thenReturn(Flux.just(AgentOpsMetricSourceLink.builder()
                .metricId(metricId)
                .sourceId(sourceId)
                .role("primary")
                .confidence(BigDecimal.valueOf(0.91))
                .build()));
        when(signalSourceRepository.findAllById(List.of(sourceId))).thenReturn(Flux.just(AgentOpsSignalSource.builder()
                .id(sourceId)
                .code("judge")
                .name("LLM Judge")
                .sourceType("evaluation")
                .owner("qa")
                .build()));
        when(domainRepository.findAllOrdered()).thenReturn(Flux.just(AgentOpsEvaluationDomain.builder()
                .code("customer-support")
                .name("Customer Support")
                .build()));
        when(domainLinkRepository.findByMetricId(metricId)).thenReturn(Flux.just(AgentOpsMetricDomainLink.builder()
                .metricId(metricId)
                .domainCode("customer-support")
                .domainName("Support")
                .build()));
        when(profileLinkRepository.findByMetricId(metricId)).thenReturn(Flux.just(AgentOpsMetricProfileLink.builder()
                .metricId(metricId)
                .profileCode("release-readiness")
                .profileName("Release Readiness")
                .weightHint(BigDecimal.valueOf(12))
                .hardGateHint(true)
                .build()));
        when(thresholdProfileRepository.findByMetricId(metricId)).thenReturn(Flux.just(AgentOpsMetricThresholdProfile.builder()
                .metricId(metricId)
                .profileCode("release-readiness")
                .passThreshold(BigDecimal.valueOf(0.9))
                .warnThreshold(BigDecimal.valueOf(0.7))
                .failThreshold(BigDecimal.valueOf(0.5))
                .hardGate(true)
                .normalization("min_max")
                .build()));

        StepVerifier.create(service.getMetricDetail(metricId))
                .assertNext(detail -> {
                    assertEquals("happy_path", detail.scenarios().getFirst().code());
                    assertEquals("judge", detail.sources().getFirst().sourceCode());
                    assertEquals("customer-support", detail.domains().getFirst().code());
                    assertEquals("Customer Support", detail.domains().getFirst().name());
                    assertEquals("release-readiness", detail.profiles().getFirst().code());
                    assertEquals(BigDecimal.valueOf(0.9), detail.thresholdProfiles().getFirst().passThreshold());
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildMetricDetailScenariosFromPersistedMetricResults() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        when(groupRepository.findAll()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findById(metricId)).thenReturn(Mono.just(metric(metricId, groupId, "accuracy", true)));
        when(metricResultRepository.findRecentByMetricCode("accuracy", 14)).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(resultId)
                .scorecardId(scorecardId)
                .metricCode("accuracy")
                .metricName("Accuracy")
                .groupCode("quality")
                .rawValue(BigDecimal.valueOf(0.91))
                .normalizedScore(BigDecimal.valueOf(0.91))
                .contribution(BigDecimal.valueOf(0.27))
                .status("PASS")
                .hardGate(true)
                .collectorType("scorecard")
                .provenance(Json.of("{\"rawSignalCode\":\"answer_correctness\"}"))
                .calculatedAt(OffsetDateTime.parse("2026-04-28T10:15:30Z"))
                .build()));
        when(auditService.getAuditEvents("metric_definition", metricId, 10)).thenReturn(Flux.empty());
        when(scenarioRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(sourceLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(domainLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(profileLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(thresholdProfileRepository.findByMetricId(metricId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getMetricDetail(metricId))
                .assertNext(detail -> {
                    assertEquals(1, detail.scenarios().size());
                    var scenario = detail.scenarios().getFirst();
                    assertEquals(resultId, scenario.id());
                    assertEquals("agentops_metric_results", scenario.source());
                    assertEquals(BigDecimal.valueOf(0.91), scenario.observedScore());
                    Map<String, Object> input = scenario.inputExample();
                    assertEquals(scorecardId, input.get("scorecardId"));
                    Map<String, Object> output = scenario.expectedOutput();
                    assertEquals("accuracy", output.get("metricCode"));
                    assertEquals(BigDecimal.valueOf(0.91), output.get("rawValue"));
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildRelatedRunsFromPersistedScorecardWhenReadModelIsMissing() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(groupRepository.findAll()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findById(metricId)).thenReturn(Mono.just(metric(metricId, groupId, "accuracy", true)));
        when(metricResultRepository.findRecentByMetricCode("accuracy", 14)).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(resultId)
                .scorecardId(scorecardId)
                .metricCode("accuracy")
                .metricName("Accuracy")
                .groupCode("quality")
                .rawValue(BigDecimal.valueOf(0.82))
                .normalizedScore(BigDecimal.valueOf(0.82))
                .status("WARN")
                .calculatedAt(OffsetDateTime.parse("2026-05-15T09:30:00Z"))
                .build()));
        when(scorecardRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .modelVersionId(modelVersionId)
                .projectId(projectId)
                .agentName("support-agent")
                .agentLevel("L3")
                .verdict("WARN")
                .build()));
        when(runReadModelRepository.findRunById(runId, projectId)).thenReturn(Mono.empty());
        when(auditService.getAuditEvents("metric_definition", metricId, 10)).thenReturn(Flux.empty());
        when(scenarioRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(sourceLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(domainLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(profileLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(thresholdProfileRepository.findByMetricId(metricId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getMetricDetail(metricId))
                .assertNext(detail -> {
                    assertEquals(1, detail.relatedRuns().size());
                    var relatedRun = detail.relatedRuns().getFirst();
                    assertEquals(runId, relatedRun.runId());
                    assertEquals(scorecardId, relatedRun.scorecardId());
                    assertEquals(resultId, relatedRun.metricResultId());
                    assertEquals(modelVersionId, relatedRun.modelVersionId());
                    assertEquals(projectId, relatedRun.projectId());
                    assertEquals("support-agent", relatedRun.agentName());
                    assertEquals("L3", relatedRun.agentLevel());
                    assertEquals("WARN", relatedRun.verdict());
                    assertEquals(BigDecimal.valueOf(0.82), relatedRun.metricValue());
                    assertNull(relatedRun.modelName());
                    assertNull(relatedRun.durationMs());
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildRelatedRunsWithReadModelTelemetryWhenAvailable() {
        UUID groupId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(groupRepository.findAll()).thenReturn(Flux.just(group(groupId, "quality", "Quality", 10)));
        when(metricDefinitionRepository.findById(metricId)).thenReturn(Mono.just(metric(metricId, groupId, "accuracy", true)));
        when(metricResultRepository.findRecentByMetricCode("accuracy", 14)).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(resultId)
                .scorecardId(scorecardId)
                .metricCode("accuracy")
                .metricName("Accuracy")
                .groupCode("quality")
                .agentName("metric-agent")
                .rawValue(BigDecimal.valueOf(0.93))
                .normalizedScore(BigDecimal.valueOf(0.93))
                .status("PASS")
                .build()));
        when(scorecardRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .projectId(projectId)
                .agentName("scorecard-agent")
                .agentLevel("L4")
                .verdict("PASS")
                .build()));
        when(runReadModelRepository.findRunById(runId, projectId)).thenReturn(Mono.just(AgentRunReadModel.builder()
                .id(runId)
                .agentName("read-model-agent")
                .agentLevel("L5")
                .modelName("gpt-4.1")
                .durationMs(1_250L)
                .costUsd(0.42)
                .totalTokens(1_024)
                .verdict("PASS")
                .build()));
        when(auditService.getAuditEvents("metric_definition", metricId, 10)).thenReturn(Flux.empty());
        when(scenarioRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(sourceLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(domainLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(profileLinkRepository.findByMetricId(metricId)).thenReturn(Flux.empty());
        when(thresholdProfileRepository.findByMetricId(metricId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getMetricDetail(metricId))
                .assertNext(detail -> {
                    var relatedRun = detail.relatedRuns().getFirst();
                    assertEquals("metric-agent", relatedRun.agentName());
                    assertEquals("L4", relatedRun.agentLevel());
                    assertEquals("gpt-4.1", relatedRun.modelName());
                    assertEquals(1_250L, relatedRun.durationMs());
                    assertEquals(BigDecimal.valueOf(0.42), relatedRun.costUsd());
                    assertEquals(1_024, relatedRun.totalTokens());
                })
                .verifyComplete();
    }

    private AgentOpsMetricGroup group(UUID id, String code, String name, int sortOrder) {
        return AgentOpsMetricGroup.builder()
                .id(id)
                .code(code)
                .name(name)
                .description(name + " metrics")
                .sortOrder(sortOrder)
                .color("#2563eb")
                .icon("shield")
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID id, UUID groupId, String code, boolean active) {
        return AgentOpsMetricDefinition.builder()
                .id(id)
                .code(code)
                .name(code)
                .description(code + " metric")
                .groupId(groupId)
                .unit("percent")
                .valueType("number")
                .direction("HIGHER_IS_BETTER")
                .defaultAggregation("AVG")
                .sourceType("scorecard")
                .active(active)
                .build();
    }

    private MetricDefinitionUpsertRequest metricRequest(
            String code,
            String groupCode,
            String direction,
            String status,
            BigDecimal pass,
            BigDecimal warn,
            BigDecimal fail
    ) {
        return new MetricDefinitionUpsertRequest(
                code,
                code,
                code,
                code + " metric",
                code + " metric",
                null,
                groupCode,
                "ratio",
                "decimal",
                direction,
                "average",
                "evaluation",
                "manual",
                code,
                null,
                "min_max",
                pass,
                warn,
                fail,
                false,
                status,
                "agentops",
                List.of(code),
                List.of(),
                List.of(),
                List.of(),
                BigDecimal.ONE,
                "tester",
                true
        );
    }

}
