package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportQualityServiceTest {

    private static final UUID SUPPORT_MODEL_VERSION_ID = UUID.fromString("41000000-0000-0000-0000-000000000002");

    @Mock
    private AgentOpsScenarioPackageRepository packageRepository;
    @Mock
    private AgentOpsPackageScenarioRepository scenarioRepository;
    @Mock
    private AgentOpsEvaluationRunRepository runRepository;
    @Mock
    private AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private ScoringRuleResolver scoringRuleResolver;
    @Mock
    private ScorecardService scorecardService;
    @Mock
    private AgentOpsRecommendationService recommendationService;
    @Mock
    private AgentOpsJsonService jsonService;
    @Mock
    private EvaluationModelVersionResolver modelVersionResolver;
    @Mock
    private AgentOpsAuditService auditService;
    @Mock
    private SupportQualityScenarioExecutionService scenarioExecutionService;
    @Mock
    private AgentOpsScenarioEvidenceService scenarioEvidenceService;
    @Mock
    private AgentOpsActorResolver actorResolver;

    private SupportQualityService service;

    @BeforeEach
    void setUp() {
        service = new SupportQualityService(
                packageRepository,
                scenarioRepository,
                runRepository,
                runScenarioRepository,
                metricDefinitionRepository,
                scorecardRepository,
                scoringRuleResolver,
                scorecardService,
                recommendationService,
                jsonService,
                modelVersionResolver,
                auditService,
                scenarioExecutionService,
                scenarioEvidenceService,
                actorResolver
        );
        lenient().when(jsonService.toMap(any())).thenReturn(java.util.Map.of());
        lenient().when(jsonService.toStringList(any())).thenReturn(java.util.List.of());
        lenient().when(jsonService.toJson(any())).thenReturn(Json.of("{}"));
        lenient().when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        lenient().when(scenarioEvidenceService.ensureScenarioEvidence(any(), any(), any())).thenReturn(Mono.empty());
        lenient().when(actorResolver.resolve(any())).thenReturn(Mono.just("security-user"));
    }

    @Test
    void shouldBuildCatalogOnlyPageWhenNoRunExists() {
        UUID packageId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(packageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.just(AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("refund")
                .name("Refund")
                .scenarioCountCache(2)
                .active(true)
                .build()));
        when(scenarioRepository.findFirstByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId)).thenReturn(Mono.just(AgentOpsPackageScenario.builder()
                .id(UUID.randomUUID())
                .packageId(packageId)
                .code("refund_item_not_as_described")
                .name("Refund - item not as described")
                .expectedOutcome(Json.of("{}"))
                .build()));
        when(modelVersionResolver.resolveSupportQuality(null, null)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(SUPPORT_MODEL_VERSION_ID)
                .build()));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("accuracy")
                .name("Accuracy")
                .description("Correctness")
                .formula("correct / total")
                .signalSource("LLM as judge")
                .build()));
        when(runRepository.findLatest(eq(packageId), eq(SUPPORT_MODEL_VERSION_ID), any(), eq("prod")))
                .thenReturn(Mono.empty());
        when(scorecardRepository.findLatest(eq(SUPPORT_MODEL_VERSION_ID), any(), any(), any(), any()))
                .thenReturn(Mono.empty());
        when(scoringRuleResolver.resolve(SUPPORT_MODEL_VERSION_ID))
                .thenReturn(Mono.just(java.util.List.of(rule(metricId, groupId))));
        when(recommendationService.getRecommendations(any(), any(), eq("open"), eq(5))).thenReturn(Flux.empty());

        var response = service.getPage(null, "refund", null, "prod", null, null, null, null, null).block();

        assertEquals("refund", response.activePackageCode());
        assertEquals(1, response.metrics().size());
        assertEquals("accuracy", response.metrics().getFirst().metricCode());
        assertEquals("no_data", response.metrics().getFirst().status());
        assertNull(response.runPreview());
    }

    @Test
    void shouldNotBuildPagePreviewFromPackageScenarioWhenRunScenarioIsMissing() {
        UUID packageId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentOpsScenarioPackage scenarioPackage = AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("refund")
                .name("Refund")
                .scenarioCountCache(1)
                .active(true)
                .build();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .packageId(packageId)
                .modelVersionId(SUPPORT_MODEL_VERSION_ID)
                .environment("prod")
                .status("completed")
                .dialogRef("dialog://" + runId)
                .build();
        when(packageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.just(scenarioPackage));
        when(modelVersionResolver.resolveSupportQuality(null, null)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(SUPPORT_MODEL_VERSION_ID)
                .build()));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runRepository.findLatest(eq(packageId), eq(SUPPORT_MODEL_VERSION_ID), any(), eq("prod")))
                .thenReturn(Mono.just(run));
        when(scorecardRepository.findLatest(eq(SUPPORT_MODEL_VERSION_ID), any(), any(), any(), any()))
                .thenReturn(Mono.empty());
        when(scoringRuleResolver.resolve(SUPPORT_MODEL_VERSION_ID)).thenReturn(Mono.just(List.of()));
        when(recommendationService.getRecommendations(any(), any(), eq("open"), eq(5))).thenReturn(Flux.empty());
        when(runScenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());

        var response = service.getPage(null, "refund", null, "prod", null, null, null, null, null).block();

        assertEquals("refund", response.activePackageCode());
        assertNull(response.runPreview());
        org.mockito.Mockito.verify(scenarioRepository, org.mockito.Mockito.never())
                .findFirstByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId);
    }

    @Test
    void shouldStartRunAndPersistScorecardLink() {
        UUID packageId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        UUID secondScenarioId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsPackageScenario firstScenario = AgentOpsPackageScenario.builder()
                .id(scenarioId)
                .packageId(packageId)
                .code("refund_item_not_as_described")
                .name("Refund - item not as described")
                .locale("en-US")
                .expectedOutcome(Json.of("{\"escalationRequired\":false}"))
                .build();
        AgentOpsPackageScenario secondScenario = AgentOpsPackageScenario.builder()
                .id(secondScenarioId)
                .packageId(packageId)
                .code("refund_damaged_item")
                .name("Refund - damaged item")
                .locale("en-US")
                .expectedOutcome(Json.of("{\"escalationRequired\":true}"))
                .build();
        when(modelVersionResolver.resolveSupportQuality(null, null)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(SUPPORT_MODEL_VERSION_ID)
                .build()));
        when(packageRepository.findByCode("refund")).thenReturn(Mono.just(AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("refund")
                .name("Refund")
                .active(true)
                .build()));
        when(scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId))
                .thenReturn(reactor.core.publisher.Flux.just(firstScenario, secondScenario));
        when(runRepository.save(any(AgentOpsEvaluationRun.class)))
                .thenAnswer(invocation -> {
                    AgentOpsEvaluationRun run = invocation.getArgument(0);
                    if (run.getId() == null) {
                        run.setId(UUID.randomUUID());
                    }
                    return Mono.just(run);
                });
        when(runRepository.findById(any(UUID.class))).thenAnswer(invocation -> Mono.just(AgentOpsEvaluationRun.builder()
                .id(invocation.getArgument(0))
                .status("running")
                .build()));
        when(scoringRuleResolver.resolve(SUPPORT_MODEL_VERSION_ID))
                .thenReturn(Mono.just(List.of(rule(metricId, groupId))));
        when(metricDefinitionRepository.findAllById(any(Iterable.class)))
                .thenReturn(Flux.just(AgentOpsMetricDefinition.builder()
                        .id(metricId)
                        .code("accuracy")
                        .sourceType("evaluation")
                        .build()));
        when(scenarioExecutionService.runScenarios(any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(List.of(
                        execution(firstScenario, BigDecimal.valueOf(84), Map.of("accuracy", BigDecimal.valueOf(0.84))),
                        execution(secondScenario, BigDecimal.valueOf(88), Map.of("accuracy", BigDecimal.valueOf(0.88)))
                )));
        when(scorecardService.calculateAndSave(eq(SUPPORT_MODEL_VERSION_ID), any(ScorecardCalculationRequest.class)))
                .thenReturn(Mono.just(ScorecardResponse.builder()
                        .id(scorecardId)
                        .modelVersionId(SUPPORT_MODEL_VERSION_ID)
                        .totalScore(BigDecimal.valueOf(86))
                        .verdict("PASS")
                        .metricScores(java.util.List.of())
                        .hardGateResults(java.util.List.of())
                        .build()));
        when(runScenarioRepository.save(any(AgentOpsEvaluationRunScenario.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        var response = service.startRun(SupportQualityRunRequest.builder()
                .packageCode("refund")
                .environment("prod")
                .agentName("SupportAgent v2.3")
                .modelName("SupportAgent v2.3")
                .build()).block();

        assertEquals("completed", response.status());
        assertEquals(scorecardId, response.scorecardId());
        org.mockito.Mockito.verify(runScenarioRepository, times(2)).save(any(AgentOpsEvaluationRunScenario.class));
        org.mockito.Mockito.verify(auditService).record(
                any(),
                eq("evaluation_run"),
                any(),
                eq("start"),
                any(),
                org.mockito.ArgumentMatchers.argThat(details -> "refund".equals(details.get("packageCode"))
                        && "SupportAgent v2.3".equals(details.get("agentName"))
                        && Integer.valueOf(2).equals(details.get("scenarioCount"))
                        && scorecardId.equals(details.get("scorecardId")))
        );
    }

    @Test
    void shouldRejectDialogWhenRunScenarioIsMissing() {
        UUID runId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .packageId(packageId)
                .dialogRef("dialog://" + runId)
                .build();
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(runScenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDialog(runId))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().equals("Dialog scenario not found for evaluation run: " + runId))
                .verify();
    }

    @Test
    void shouldRejectRunPreviewWhenRunScenarioIsMissing() {
        UUID runId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .packageId(packageId)
                .dialogRef("dialog://" + runId)
                .build();
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(packageRepository.findById(packageId)).thenReturn(Mono.just(AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("refund")
                .name("Refund")
                .build()));
        when(runScenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getRunPreview(runId))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().equals("Evaluation run has no persisted scenario result: " + runId))
                .verify();
    }

    private ScoringMetricRule rule(UUID metricId, UUID groupId) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.randomUUID())
                .metricId(metricId)
                .groupId(groupId)
                .metricCode("accuracy")
                .metricName("Accuracy")
                .groupCode("quality")
                .groupName("Quality")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.valueOf(0.9))
                .warnThreshold(BigDecimal.valueOf(0.8))
                .failThreshold(BigDecimal.valueOf(0.6))
                .aggregation("average")
                .sortOrder(1)
                .build();
    }

    private SupportQualityScenarioExecutionService.ScenarioExecution execution(
            AgentOpsPackageScenario scenario,
            BigDecimal score,
            Map<String, BigDecimal> metricValues
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new SupportQualityScenarioExecutionService.ScenarioExecution(
                scenario,
                "completed",
                score,
                "PASS",
                false,
                false,
                "low",
                metricValues,
                Map.of(),
                List.of(),
                null,
                Map.of(),
                null,
                UUID.randomUUID(),
                "llm_model",
                120,
                now,
                now,
                AgentOpsJsonSchemaValidationService.ValidationResult.skipped()
        );
    }
}
