package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentEvaluationPanelServiceTest {

    private static final OffsetDateTime CURRENT_START = OffsetDateTime.parse("2026-04-20T00:00:00Z");
    private static final OffsetDateTime CURRENT_END = OffsetDateTime.parse("2026-04-28T00:00:00Z");
    private static final OffsetDateTime BASELINE_START = OffsetDateTime.parse("2026-04-12T00:00:00Z");
    private static final OffsetDateTime BASELINE_END = OffsetDateTime.parse("2026-04-20T00:00:00Z");

    private AgentEvaluationPanelService service;
    private AgentOpsJsonService jsonService;

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private RunLineageService runLineageService;
    @Mock
    private AgentMetricsDashboardService metricsDashboardService;
    @Mock
    private AgentOpsRecommendationService recommendationService;
    @Mock
    private AgentRegistryService agentRegistryService;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsEvaluationRunScenarioRepository scenarioRepository;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new AgentEvaluationPanelService(
                runInspectorService,
                runLineageService,
                metricsDashboardService,
                recommendationService,
                agentRegistryService,
                scorecardRepository,
                metricResultRepository,
                runReadModelRepository,
                scenarioRepository,
                jsonService
        );
    }

    @Test
    void shouldAggregateRiskGuardSignalsAndFailedAssertions() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID baselineScorecardId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("workflow-orchestrator")
                .agentLevel("L4")
                .status("completed")
                .verdict("WARN")
                .startedAt(CURRENT_START.plusHours(10))
                .durationMs(16_230L)
                .modelName("gpt-4o-2024-05-13")
                .totalTokens(185_100)
                .inputPayload(json(Map.of("scenario_id", "SC-03")))
                .outputResult(json(Map.of("answer_status", "missing")))
                .build();
        AgentOpsScorecard current = scorecard(
                scorecardId,
                runId,
                modelVersionId,
                projectId,
                BigDecimal.valueOf(76),
                "WARN",
                Map.of("reliability", 60, "security", 91, "coverage", 80),
                List.of(Map.of(
                        "metricCode", "reliability",
                        "metricName", "Надежность",
                        "groupCode", "reliability",
                        "normalizedScore", 60,
                        "weightPercent", 20,
                        "contribution", 12,
                        "status", "fail",
                        "hardGate", true
                )),
                List.of(Map.of(
                        "metricCode", "reliability",
                        "metricName", "Надежность",
                        "groupCode", "reliability",
                        "rawValue", 60,
                        "failThreshold", 70,
                        "passed", false,
                        "hardGateAction", "block",
                        "actualValue", 60,
                        "thresholdLabel", ">= 70",
                        "status", "failed"
                ))
        );
        AgentOpsScorecard baseline = scorecard(
                baselineScorecardId,
                UUID.randomUUID(),
                modelVersionId,
                projectId,
                BigDecimal.valueOf(90),
                "PASS",
                Map.of("reliability", 92, "security", 92, "coverage", 86),
                List.of(),
                List.of()
        );
        RunInspectorResponse inspector = inspector(runId, scorecardId, modelVersionId, projectId);
        AgentOpsEvaluationRunScenario scenario = AgentOpsEvaluationRunScenario.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scenarioId(UUID.randomUUID())
                .scorecardId(scorecardId)
                .status("failed")
                .verdict("FAILED")
                .score(BigDecimal.valueOf(61))
                .riskLevel("high")
                .escalationRequired(true)
                .metadata(json(Map.of("scenarioCode", "SC-03", "title", "Answer must contain status")))
                .build();

        when(runReadModelRepository.findRunById(runId, projectId)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(current));
        when(runInspectorService.getRunInspector(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                eq("response_time"),
                eq("reliability"),
                eq(true)
        )).thenReturn(Mono.just(inspector));
        when(runLineageService.getRunLineage(eq(runId), eq(modelVersionId), eq(projectId), eq("response_time"), eq("reliability")))
                .thenReturn(Mono.just(emptyLineage(runId, scorecardId, modelVersionId, projectId)));
        when(metricsDashboardService.getDashboard(
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq("L4"),
                eq(null),
                eq("workflow-orchestrator"),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(50)
        )).thenReturn(Mono.just(emptyDashboard(projectId, modelVersionId)));
        when(metricsDashboardService.getDashboard(
                eq(null),
                eq(null),
                any(),
                any(),
                any(),
                any(),
                eq(null),
                eq(null),
                eq(null),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(500)
        )).thenReturn(Mono.just(emptyDashboard(projectId, modelVersionId)));
        when(metricResultRepository.findByScorecardId(scorecardId)).thenReturn(Flux.empty());
        when(scorecardRepository.findLatestForAgentLevel(
                eq(modelVersionId),
                eq(projectId),
                eq("workflow-orchestrator"),
                eq("L4"),
                eq(BASELINE_START),
                eq(BASELINE_END)
        )).thenReturn(Mono.just(baseline));
        when(runReadModelRepository.findRuns(any(Instant.class), any(Instant.class), eq(projectId), eq(200)))
                .thenReturn(Flux.just(run));
        when(scorecardRepository.findForTrend(eq(projectId), eq(modelVersionId), any(), any(), eq(500)))
                .thenReturn(Flux.just(current, baseline));
        when(scenarioRepository.findByRunId(runId)).thenReturn(Flux.just(scenario));
        when(recommendationService.getRecommendations(projectId, "workflow-orchestrator", null, 10))
                .thenReturn(Flux.empty());
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(new AgentDefinition(
                "workflow-orchestrator",
                "Оркестратор workflow",
                "com.svedentsov.qa.agent.workflow.WorkflowOrchestratorAgent",
                AgentLevel.L4,
                AgentCategory.EXECUTIVE,
                List.of("agentops"),
                "workflow-orchestrator",
                null,
                null,
                null
        )));

        StepVerifier.create(service.getPanel(
                        runId,
                        modelVersionId,
                        projectId,
                        CURRENT_START.toInstant(),
                        CURRENT_END.toInstant(),
                        BASELINE_START.toInstant(),
                        BASELINE_END.toInstant(),
                        "response_time",
                        "reliability",
                        true
                ))
                .assertNext(panel -> {
                    assertThat(panel.context().baselineFound()).isTrue();
                    assertThat(panel.agentCatalog())
                            .singleElement()
                            .satisfies(group -> {
                                assertThat(group.level()).isEqualTo("L4");
                                assertThat(group.title()).isEqualTo("Оркестраторы и командиры");
                                assertThat(group.agents())
                                        .singleElement()
                                        .satisfies(agent -> {
                                            assertThat(agent.name()).isEqualTo("workflow-orchestrator");
                                            assertThat(agent.selected()).isTrue();
                                        });
                            });
                    assertThat(panel.dataTabs().metricsImpact()).hasSize(1);
                    assertThat(panel.dataTabs().extractedSignals()).hasSize(1);
                    assertThat(panel.verdictRail().canApproveBaseline()).isFalse();
                    assertThat(panel.verdictRail().regressionRisk().status()).isEqualTo("warn");
                    assertThat(panel.verdictRail().blockers()).contains(
                            "Нарушений жестких порогов: 1",
                            "Блокирующих проверок качества: 1"
                    );
                    assertThat(panel.failedAssertions())
                            .extracting(AgentEvaluationPanelResponse.FailedAssertionDto::code)
                            .contains("hard_gate_reliability", "quality_timeout", "missing_response_time", "scenario_SC-03");
                    assertThat(panel.failedAssertions().get(0).severity()).isEqualTo("critical");
                    assertThat(panel.runHistory())
                            .singleElement()
                            .satisfies(row -> {
                                assertThat(row.totalScore()).isEqualByComparingTo("76");
                                assertThat(row.verdict()).isEqualTo("WARN");
                            });
                })
                .verifyComplete();
    }

    @Test
    void shouldUsePersistedMetricResultsAsMetricsImpactWhenInspectorHasNoImpactRows() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID metricResultId = UUID.randomUUID();

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("workflow-orchestrator")
                .agentLevel("L4")
                .status("completed")
                .verdict("WARN")
                .startedAt(CURRENT_START.plusHours(10))
                .inputPayload(json(Map.of("scenario_id", "SC-03")))
                .outputResult(json(Map.of("answer_status", "missing")))
                .build();
        AgentOpsScorecard current = scorecard(
                scorecardId,
                runId,
                modelVersionId,
                projectId,
                BigDecimal.valueOf(76),
                "WARN",
                Map.of("reliability", 60),
                List.of(Map.of(
                        "metricCode", "reliability",
                        "metricName", "РќР°РґРµР¶РЅРѕСЃС‚СЊ",
                        "groupCode", "reliability",
                        "normalizedScore", 60,
                        "weightPercent", 20,
                        "contribution", 12,
                        "status", "fail"
                )),
                List.of()
        );
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(metricResultId)
                .scorecardId(scorecardId)
                .metricCode("reliability")
                .metricName("РќР°РґРµР¶РЅРѕСЃС‚СЊ")
                .groupCode("reliability")
                .groupName("РќР°РґРµР¶РЅРѕСЃС‚СЊ")
                .rawValue(BigDecimal.valueOf(60))
                .normalizedScore(BigDecimal.valueOf(60))
                .weightPercent(BigDecimal.valueOf(20))
                .contribution(BigDecimal.valueOf(12))
                .status("fail")
                .provenance(json(Map.of("signalCodes", List.of("response_time"))))
                .build();

        when(runReadModelRepository.findRunById(runId, projectId)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(current));
        when(runInspectorService.getRunInspector(eq(runId), eq(modelVersionId), eq(projectId), eq(null), eq(null), eq(false)))
                .thenReturn(Mono.just(inspector(runId, scorecardId, modelVersionId, projectId, false)));
        when(runLineageService.getRunLineage(eq(runId), eq(modelVersionId), eq(projectId), eq(null), eq(null)))
                .thenReturn(Mono.just(emptyLineage(runId, scorecardId, modelVersionId, projectId)));
        when(metricsDashboardService.getDashboard(
                eq(projectId),
                eq(modelVersionId),
                any(),
                any(),
                any(),
                any(),
                eq("L4"),
                eq(null),
                eq("workflow-orchestrator"),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(50)
        )).thenReturn(Mono.just(emptyDashboard(projectId, modelVersionId)));
        when(metricsDashboardService.getDashboard(
                eq(null),
                eq(null),
                any(),
                any(),
                any(),
                any(),
                eq(null),
                eq(null),
                eq(null),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(500)
        )).thenReturn(Mono.just(emptyDashboard(projectId, modelVersionId)));
        when(metricResultRepository.findByScorecardId(scorecardId)).thenReturn(Flux.just(metricResult));
        when(scorecardRepository.findLatestForAgentLevel(
                eq(modelVersionId),
                eq(projectId),
                eq("workflow-orchestrator"),
                eq("L4"),
                eq(BASELINE_START),
                eq(BASELINE_END)
        )).thenReturn(Mono.empty());
        when(runReadModelRepository.findRuns(any(Instant.class), any(Instant.class), eq(projectId), eq(200)))
                .thenReturn(Flux.just(run));
        when(scorecardRepository.findForTrend(eq(projectId), eq(modelVersionId), any(), any(), eq(500)))
                .thenReturn(Flux.just(current));
        when(scenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, "workflow-orchestrator", null, 10))
                .thenReturn(Flux.empty());
        when(agentRegistryService.getAllAgents()).thenReturn(List.of());

        StepVerifier.create(service.getPanel(
                        runId,
                        modelVersionId,
                        projectId,
                        CURRENT_START.toInstant(),
                        CURRENT_END.toInstant(),
                        BASELINE_START.toInstant(),
                        BASELINE_END.toInstant(),
                        null,
                        null,
                        false
                ))
                .assertNext(panel -> assertThat(panel.dataTabs().metricsImpact())
                        .singleElement()
                        .satisfies(metric -> {
                            assertThat(metric.metricResultId()).isEqualTo(metricResultId);
                            assertThat(metric.metricCode()).isEqualTo("reliability");
                            assertThat(metric.signalCodes()).containsExactly("response_time");
                        }))
                .verifyComplete();
    }

    @Test
    void shouldRecoverHeaderContextAndNormalizeDashboardOnlyKpiStates() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("test-detail")
                .status("SUCCESS")
                .verdict("pass")
                .startedAt(CURRENT_START.plusHours(12))
                .durationMs(24_199L)
                .inputPayload(json(Map.of("projectId", projectId.toString())))
                .outputResult(json(Map.of()))
                .build();
        RunInspectorResponse inspector = inspector(runId, scorecardId, null, projectId, false);
        AgentMetricsDashboardResponse dashboard = dashboardWithKpis(projectId, null, List.of(
                AgentMetricsDashboardResponse.KpiDto.builder()
                        .key("hard_gate_violations")
                        .title("Нарушения жестких ограничений")
                        .value(BigDecimal.ZERO)
                        .formattedValue("0")
                        .severity("critical")
                        .sourceMetricCode("hard_gate_violations")
                        .build(),
                AgentMetricsDashboardResponse.KpiDto.builder()
                        .key("drift_risk")
                        .title("Риск дрифта")
                        .value(null)
                        .formattedValue(null)
                        .severity("good")
                        .sourceMetricCode("drift_score")
                        .build()
        ));

        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.empty());
        when(runInspectorService.getRunInspector(eq(runId), eq(null), eq(projectId), eq(null), eq(null), eq(false)))
                .thenReturn(Mono.just(inspector));
        when(runLineageService.getRunLineage(eq(runId), eq(null), eq(projectId), eq(null), eq(null)))
                .thenReturn(Mono.just(emptyLineage(runId, scorecardId, null, projectId)));
        when(metricsDashboardService.getDashboard(
                eq(projectId),
                eq(null),
                any(),
                any(),
                any(),
                any(),
                eq("L2"),
                eq(null),
                eq("test-detail"),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(50)
        )).thenReturn(Mono.just(dashboard));
        when(metricsDashboardService.getDashboard(
                eq(null),
                eq(null),
                any(),
                any(),
                any(),
                any(),
                eq(null),
                eq(null),
                eq(null),
                eq("lastRunAt"),
                eq("desc"),
                eq(0),
                eq(500)
        )).thenReturn(Mono.just(dashboardWithKpis(projectId, null, List.of())));
        when(runReadModelRepository.findRuns(any(Instant.class), any(Instant.class), eq(projectId), eq(200)))
                .thenReturn(Flux.just(run));
        when(scorecardRepository.findForTrend(eq(projectId), eq(null), any(), any(), eq(500)))
                .thenReturn(Flux.empty());
        when(scenarioRepository.findByRunId(runId)).thenReturn(Flux.empty());
        when(recommendationService.getRecommendations(projectId, "test-detail", null, 10))
                .thenReturn(Flux.empty());
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(new AgentDefinition(
                "test-detail",
                "Test detail",
                "com.svedentsov.qa.agent.TestDetailAgent",
                AgentLevel.L2,
                AgentCategory.TESTING,
                List.of("agentops"),
                "test-detail",
                null,
                null,
                null
        )));

        StepVerifier.create(service.getPanel(
                        runId,
                        null,
                        null,
                        CURRENT_START.toInstant(),
                        CURRENT_END.toInstant(),
                        BASELINE_START.toInstant(),
                        BASELINE_END.toInstant(),
                        null,
                        null,
                        false
                ))
                .assertNext(panel -> {
                    assertThat(panel.header().projectId()).isEqualTo(projectId);
                    assertThat(panel.header().agentLevel()).isEqualTo("L2");
                    assertThat(panel.kpis())
                            .filteredOn(kpi -> "hard_gate_violations".equals(kpi.key()))
                            .singleElement()
                            .satisfies(kpi -> {
                                assertThat(kpi.severity()).isEqualTo("pass");
                                assertThat(kpi.statusLabel()).isEqualTo("Хорошо");
                            });
                    assertThat(panel.kpis())
                            .filteredOn(kpi -> "drift_risk".equals(kpi.key()))
                            .singleElement()
                            .satisfies(kpi -> {
                                assertThat(kpi.severity()).isEqualTo("no_data");
                                assertThat(kpi.statusLabel()).isEqualTo("Нет данных");
                            });
                })
                .verifyComplete();
    }

    private AgentOpsScorecard scorecard(
            UUID scorecardId,
            UUID runId,
            UUID modelVersionId,
            UUID projectId,
            BigDecimal totalScore,
            String verdict,
            Map<String, Integer> groupScores,
            List<Map<String, Object>> metricScores,
            List<Map<String, Object>> hardGates
    ) {
        return AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .modelVersionId(modelVersionId)
                .projectId(projectId)
                .agentName("workflow-orchestrator")
                .agentLevel("L4")
                .periodStart(CURRENT_START)
                .periodEnd(CURRENT_END)
                .totalScore(totalScore)
                .verdict(verdict)
                .groupScores(json(groupScores))
                .metricScores(json(metricScores))
                .hardGateResults(json(hardGates))
                .calculatedAt(CURRENT_END)
                .build();
    }

    private RunInspectorResponse inspector(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId) {
        return inspector(runId, scorecardId, modelVersionId, projectId, true);
    }

    private RunInspectorResponse inspector(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId, boolean includeMetricsImpact) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .agentName("workflow-orchestrator")
                        .agentLevel("L4")
                        .status("completed")
                        .verdict("WARN")
                        .startedAt(CURRENT_START.plusHours(10))
                        .durationMs(16_230L)
                        .totalScore(BigDecimal.valueOf(76))
                        .calculatedAt(CURRENT_END)
                        .build())
                .tabs(List.of())
                .rawSignals(List.of(RunInspectorResponse.SignalValueDto.builder()
                        .id(UUID.randomUUID())
                        .code("response_time")
                        .displayName("Время ответа")
                        .signalType("raw")
                        .value(BigDecimal.valueOf(4.87))
                        .numericValue(BigDecimal.valueOf(4.87))
                        .unit("s")
                        .qualityStatus("warning")
                        .usedMetricCodes(List.of("reliability"))
                        .build()))
                .derivedSignals(List.of())
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(UUID.randomUUID())
                        .eventType("tool_call")
                        .name("get_workflow_status")
                        .status("success")
                        .startedAt(CURRENT_START.plusHours(10))
                        .durationMs(830L)
                        .payload(Map.of("signalCode", "response_time"))
                        .build()))
                .toolCalls(List.of())
                .evidence(List.of())
                .metricsImpact(includeMetricsImpact ? List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricResultId(UUID.randomUUID())
                        .metricCode("reliability")
                        .metricName("Надежность")
                        .groupCode("reliability")
                        .rawValue(BigDecimal.valueOf(60))
                        .normalizedScore(BigDecimal.valueOf(60))
                        .weightPercent(BigDecimal.valueOf(20))
                        .contribution(BigDecimal.valueOf(12))
                        .status("fail")
                        .signalCodes(List.of("response_time"))
                        .build()) : List.of())
                .extractedSignals(List.of(RunInspectorResponse.ExtractedSignalRowDto.builder()
                        .id(UUID.randomUUID())
                        .signalCode("response_time")
                        .displayName("Время ответа")
                        .rawValue(BigDecimal.valueOf(4.87))
                        .rawValuePreview("4.87s")
                        .qualityStatus("warning")
                        .usedMetricCodes(List.of("reliability"))
                        .build()))
                .scoreSummary(RunInspectorResponse.ScoreSummaryDto.builder()
                        .totalScore(BigDecimal.valueOf(76))
                        .verdict("WARN")
                        .groups(List.of(RunInspectorResponse.ScoreGroupDto.builder()
                                .code("reliability")
                                .label("Надежность")
                                .normalizedScore(BigDecimal.valueOf(60))
                                .build()))
                        .build())
                .anomalies(List.of())
                .suspiciousValues(List.of(RunInspectorResponse.SuspiciousValueDto.builder()
                        .signalCode("hallucination_risk")
                        .displayName("Hallucination risk")
                        .value(BigDecimal.valueOf(12.3))
                        .severity("high")
                        .threshold(BigDecimal.valueOf(10))
                        .build()))
                .missingSignals(List.of(RunInspectorResponse.MissingSignalDto.builder()
                        .signalCode("response_time")
                        .displayName("Время ответа")
                        .expectedFrequency("present")
                        .scoreImpact(BigDecimal.valueOf(4))
                        .delayed(false)
                        .build()))
                .triggeredChecks(List.of(RunInspectorResponse.TriggeredCheckDto.builder()
                        .code("quality_timeout")
                        .name("Время ответа в пределах SLA")
                        .source("signal_quality")
                        .severity("high")
                        .status("failed")
                        .description("Время ответа превышает SLA")
                        .signalCode("response_time")
                        .metricCode("reliability")
                        .actualValue(BigDecimal.valueOf(4.87))
                        .expectedValue("< 4.00")
                        .scoreImpact(BigDecimal.valueOf(5))
                        .build()))
                .scoreImpact(RunInspectorResponse.ScoreImpactDto.builder().items(List.of()).build())
                .confidenceImpact(RunInspectorResponse.ConfidenceImpactDto.builder().build())
                .recommendations(List.of())
                .selectedContext(RunInspectorResponse.SelectedContextDto.builder()
                        .selectedSignalCode("response_time")
                        .selectedMetricCode("reliability")
                        .traceEvents(List.of())
                        .evidence(List.of())
                        .notes(List.of())
                        .build())
                .build();
    }

    private RunLineageResponse emptyLineage(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId) {
        return RunLineageResponse.builder()
                .runHeader(RunLineageResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .agentName("workflow-orchestrator")
                        .agentLevel("L4")
                        .status("completed")
                        .build())
                .pipelineStages(List.of())
                .legend(List.of())
                .eventRows(List.of())
                .relatedArtifacts(List.of())
                .build();
    }

    private AgentMetricsDashboardResponse emptyDashboard(UUID projectId, UUID modelVersionId) {
        return dashboardWithKpis(projectId, modelVersionId, List.of());
    }

    private AgentMetricsDashboardResponse dashboardWithKpis(
            UUID projectId,
            UUID modelVersionId,
            List<AgentMetricsDashboardResponse.KpiDto> kpis
    ) {
        return AgentMetricsDashboardResponse.builder()
                .headerMeta(AgentMetricsDashboardResponse.HeaderMetaDto.builder()
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(CURRENT_START.toInstant())
                        .periodEnd(CURRENT_END.toInstant())
                        .compareStart(BASELINE_START.toInstant())
                        .compareEnd(BASELINE_END.toInstant())
                        .baselineFound(true)
                        .dataQualityStatus("complete")
                        .dataQualityWarnings(List.of())
                        .build())
                .kpis(kpis)
                .levelSummaries(List.of())
                .agents(List.of())
                .topRisks(List.of())
                .degradingMetrics(List.of())
                .recommendedActions(List.of())
                .hardGateSummary(AgentMetricsDashboardResponse.HardGateSummaryDto.builder()
                        .totalViolations(0)
                        .violatingAgents(List.of())
                        .violatingMetrics(List.of())
                        .items(List.of())
                        .build())
                .pageMeta(AgentMetricsDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(0)
                        .returned(0)
                        .total(0)
                        .hasMore(false)
                        .build())
                .build();
    }

    private Json json(Object value) {
        return jsonService.toJson(value);
    }
}
