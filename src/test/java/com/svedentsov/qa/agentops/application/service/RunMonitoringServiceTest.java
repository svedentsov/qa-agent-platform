package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ReviewerInputRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringRecentRunsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class RunMonitoringServiceTest {

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private AgentEvaluationPanelService evaluationPanelService;
    @Mock
    private AgentOpsScenarioBuilderService scenarioBuilderService;
    @Mock
    private SignalCoverageMatrixService signalCoverageMatrixService;
    @Mock
    private AgentOpsEvaluationRunRepository runRepository;
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private RunInspectorRuntimePersistenceService runtimePersistenceService;
    @Mock
    private AgentOpsActorResolver actorResolver;
    @Mock
    private AgentOpsAuditService auditService;

    private RunMonitoringService service;

    @BeforeEach
    void setUp() {
        service = new RunMonitoringService(
                runInspectorService,
                evaluationPanelService,
                scenarioBuilderService,
                signalCoverageMatrixService,
                runRepository,
                runReadModelRepository,
                runtimePersistenceService,
                actorResolver,
                auditService
        );
        lenient().when(runRepository.findById(any(UUID.class))).thenReturn(Mono.empty());
        lenient().when(runtimePersistenceService.recordRuntime(any(), any())).thenReturn(Mono.empty());
        lenient().when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
    }

    @Test
    void shouldBuildSnapshotFromInspectorSignals() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:13:02Z");
        when(runInspectorService.getRunInspector(eq(runId), isNull(), isNull(), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.just(inspector(runId, startedAt)));
        when(evaluationPanelService.getPanel(
                eq(runId), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false)
        )).thenReturn(Mono.error(new IllegalStateException("panel unavailable")));
        when(scenarioBuilderService.getRunSteps(runId)).thenReturn(Mono.just(List.of()));

        StepVerifier.create(service.getSnapshot(runId, null, null))
                .assertNext(snapshot -> {
                    assertEquals(runId, snapshot.header().runId());
                    assertEquals("running", snapshot.header().status());
                    assertTrue(snapshot.header().active());
                    assertEquals("Аналитик требований", snapshot.metadata().get(1).value());
                    assertEquals("prompt_v12", snapshot.metadata().get(3).value());
                    assertEquals("req_dataset_2025_05", snapshot.metadata().get(4).value());
                    assertEquals("1 024 записей", snapshot.metadata().get(4).secondary());
                    assertEquals(65, snapshot.currentTask().progressPercent());
                    assertEquals(665L, snapshot.currentTask().processedItems());
                    assertEquals(1024L, snapshot.currentTask().totalItems());
                    assertEquals(292000L, snapshot.currentTask().estimatedRemainingMs());
                    assertEquals("Вызов агента", snapshot.currentTask().title());
                    assertEquals("-7.3%", snapshot.metricRail().baselineComparison().value());
                    assertEquals("инспектор прогона", snapshot.metricRail().tiles().get(0).sourceLabel());
                    assertTrue(snapshot.metricRail().tiles().get(0).description().contains("уверенности"));
                    assertEquals(1, snapshot.decisionHistory().size());
                    assertEquals("Утверждено", snapshot.decisionHistory().get(0).decisionLabel());
                    assertEquals("qa-lead", snapshot.decisionHistory().get(0).reviewerId());
                    assertEquals("Проверено после регрессии.", snapshot.decisionHistory().get(0).comment());
                    assertFalse(snapshot.actions().approve().enabled());
                    assertEquals("Дождитесь завершения прогона.", snapshot.actions().approve().disabledReason());
                    assertEquals("Диагностика прогона", snapshot.diagnostics().title());
                    assertEquals("monitoring", snapshot.diagnostics().status());
                    assertEquals(1, snapshot.pipelineComparison().plannedSteps());
                    assertEquals(1, snapshot.pipelineComparison().activeSteps());
                    assertTrue(snapshot.pageState().streamRecommended());
                    assertEquals("stale", snapshot.pageState().streamMode());
                })
                .verifyComplete();
    }

    @Test
    void shouldExposeBaselineComparisonAndCacheSnapshot() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:13:02Z");
        when(runInspectorService.getRunInspector(eq(runId), isNull(), isNull(), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.just(inspector(runId, startedAt)));
        when(evaluationPanelService.getPanel(
                eq(runId), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false)
        )).thenReturn(Mono.just(panel(runId, startedAt)));
        when(scenarioBuilderService.getRunSteps(runId)).thenReturn(Mono.just(List.of()));

        StepVerifier.create(service.getSnapshot(runId, null, null))
                .assertNext(snapshot -> {
                    assertEquals(1, snapshot.runComparison().size());
                    RunMonitoringResponse.RunComparisonDto comparison = snapshot.runComparison().get(0);
                    assertEquals("matching_quality", comparison.key());
                    assertEquals("Качество сопоставления", comparison.label());
                    assertEquals("0.842", comparison.currentValue());
                    assertEquals("0.915", comparison.baselineValue());
                    assertEquals("-7.3%", comparison.delta());
                })
                .verifyComplete();

        StepVerifier.create(service.getSnapshot(runId, null, null))
                .assertNext(snapshot -> assertEquals(1, snapshot.runComparison().size()))
                .verifyComplete();

        verify(runInspectorService, times(1)).getRunInspector(eq(runId), isNull(), isNull(), isNull(), isNull(), eq(false));
        verify(evaluationPanelService, times(1)).getPanel(
                eq(runId), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false)
        );
        verify(scenarioBuilderService, times(1)).getRunSteps(runId);
    }

    @Test
    void shouldNotInventPipelineStepWhenPipelineDetailsAreMissing() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:13:02Z");
        when(runInspectorService.getRunInspector(eq(runId), isNull(), isNull(), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.just(inspectorWithoutPipelineDetails(runId, startedAt)));
        when(evaluationPanelService.getPanel(
                eq(runId), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false)
        )).thenReturn(Mono.error(new IllegalStateException("panel unavailable")));
        when(scenarioBuilderService.getRunSteps(runId)).thenReturn(Mono.just(List.of()));

        StepVerifier.create(service.getSnapshot(runId, null, null))
                .assertNext(snapshot -> {
                    assertTrue(snapshot.timeline().steps().isEmpty());
                    assertTrue(snapshot.currentTask().visible());
                    assertEquals("runtime-progress", snapshot.currentTask().stepId());
                    assertEquals("Прогон выполняется", snapshot.currentTask().title());
                    assertEquals(65, snapshot.currentTask().progressPercent());
                    assertEquals(665L, snapshot.currentTask().processedItems());
                    assertEquals(1024L, snapshot.currentTask().totalItems());
                    assertTrue(snapshot.pageState().warnings().stream()
                            .anyMatch(warning -> warning.contains("без синтетической цепочки")));
                })
                .verifyComplete();
    }

    @Test
    void shouldNormalizeDecisionAndRecordReviewerInput() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime reviewedAt = OffsetDateTime.parse("2026-05-21T10:30:00Z");
        when(signalCoverageMatrixService.recordReviewerInput(eq(runId), any(ReviewerInputRequest.class)))
                .thenReturn(Mono.just(SignalCoverageMatrixResponse.ReviewerInputResponse.builder()
                        .runId(runId)
                        .decision("accepted")
                        .score(BigDecimal.valueOf(0.84))
                        .reviewerId("qa-lead")
                        .reviewedAt(reviewedAt)
                        .qualityStatus("high")
                        .recordedSignals(List.of("reviewer_decision"))
                        .recordedAt(reviewedAt)
                        .build()));
        when(runRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder()
                .id(runId)
                .status("completed")
                .build()));
        when(runRepository.save(any(AgentOpsEvaluationRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.submitDecision(runId, RunMonitoringDecisionRequest.builder()
                        .decision("approve")
                        .score(BigDecimal.valueOf(0.84))
                        .reviewerId("qa-lead")
                        .reviewedAt(reviewedAt)
                        .provenance(Map.of("ui", "run-monitoring"))
                        .build()))
                .assertNext(response -> {
                    assertEquals(runId, response.runId());
                    assertEquals("accepted", response.decision());
                    assertEquals("recorded", response.status());
                    assertEquals(List.of("reviewer_decision"), response.recordedSignals());
                })
                .verifyComplete();

        ArgumentCaptor<ReviewerInputRequest> requestCaptor = ArgumentCaptor.forClass(ReviewerInputRequest.class);
        verify(signalCoverageMatrixService).recordReviewerInput(eq(runId), requestCaptor.capture());
        ReviewerInputRequest request = requestCaptor.getValue();
        assertEquals("accepted", request.decision());
        assertEquals("qa-lead", request.reviewerId());
        assertEquals("run_monitoring", request.provenance().get("source"));
        assertEquals("run-monitoring", request.provenance().get("ui"));
        ArgumentCaptor<AgentOpsEvaluationRun> runCaptor = ArgumentCaptor.forClass(AgentOpsEvaluationRun.class);
        verify(runRepository).save(runCaptor.capture());
        assertEquals("approved", runCaptor.getValue().getStatus());
    }

    @Test
    void shouldListRecentRunsForMonitoringStartPage() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(runReadModelRepository.findRuns(any(Instant.class), any(Instant.class), eq(projectId), eq(12)))
                .thenReturn(Flux.just(AgentRunReadModel.builder()
                        .id(runId)
                        .agentName("Аналитик требований")
                        .modelName("gpt-4o")
                        .status("running")
                        .startedAt(OffsetDateTime.parse("2026-05-21T10:13:02Z"))
                        .durationMs(120000L)
                        .costUsd(0.0842)
                        .totalTokens(1240000)
                        .build()));

        StepVerifier.create(service.listRecentRuns(projectId, 12))
                .assertNext(response -> {
                    assertEquals(1, response.runs().size());
                    RunMonitoringRecentRunsResponse.RecentRunDto run = response.runs().get(0);
                    assertEquals(runId, run.runId());
                    assertEquals("Прогон выполняется", run.statusLabel());
                    assertTrue(run.active());
                    assertEquals("/agentops/runs/" + runId + "/monitoring", run.monitoringPath());
                })
                .verifyComplete();
    }

    private RunInspectorResponse inspector(UUID runId, OffsetDateTime startedAt) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .status("running")
                        .operationalStatus("running")
                        .agentName("Аналитик требований")
                        .agentLevel("v1.7.4")
                        .scenario("Сценарий_сопоставление_требований")
                        .modelName("gpt-4o")
                        .startedAt(startedAt)
                        .durationMs(767000L)
                        .totalTokens(1_240_000)
                        .inputTokens(900_000)
                        .outputTokens(340_000)
                        .costUsd(BigDecimal.valueOf(0.0842))
                        .confidence(BigDecimal.valueOf(0.842))
                        .adjustedScore(BigDecimal.valueOf(0.842))
                        .calculatedAt(startedAt.plusMinutes(1))
                        .build())
                .rawSignals(List.of(
                        signal("processed_items", 665, Map.of(
                                "promptVersion", "prompt_v12",
                                "datasetName", "req_dataset_2025_05"
                        )),
                        signal("total_items", 1024),
                        signal("current_step_percent", 65),
                        signal("estimated_remaining_ms", 292000),
                        signal("format_errors", 2),
                        signal("format_warnings", 5),
                        signal("matching_quality_score", BigDecimal.valueOf(0.842)),
                        signal("matching_quality_delta_percent", BigDecimal.valueOf(-7.3)),
                        signal("reviewer_decision", Map.of(
                                        "decision", "accepted",
                                        "reviewerId", "qa-lead",
                                        "reviewedAt", startedAt.plusMinutes(5).toString()
                                ),
                                Map.of("createdBy", "qa-lead")),
                        signal("reviewer_comment", "Проверено после регрессии."),
                        signal("reviewer_score", BigDecimal.valueOf(0.84))
                ))
                .derivedSignals(List.of())
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(UUID.randomUUID())
                        .eventType("agent_call")
                        .name("Вызов агента")
                        .status("running")
                        .startedAt(startedAt.plusSeconds(29))
                        .durationMs(151000L)
                        .payload(Map.of("processedItems", 665, "totalItems", 1024))
                        .build()))
                .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricCode("matching_quality")
                        .metricName("Качество сопоставления")
                        .rawValue(BigDecimal.valueOf(0.842))
                        .normalizedScore(BigDecimal.valueOf(0.842))
                        .build()))
                .evidence(List.of())
                .triggeredChecks(List.of())
                .scoreImpact(RunInspectorResponse.ScoreImpactDto.builder()
                        .adjustedScore(BigDecimal.valueOf(0.842))
                        .items(List.of())
                        .build())
                .confidenceImpact(RunInspectorResponse.ConfidenceImpactDto.builder()
                        .finalConfidence(BigDecimal.valueOf(0.842))
                        .build())
                .recommendations(List.of())
                .build();
    }

    private AgentEvaluationPanelResponse panel(UUID runId, OffsetDateTime startedAt) {
        return AgentEvaluationPanelResponse.builder()
                .header(AgentEvaluationPanelResponse.HeaderDto.builder()
                        .runId(runId)
                        .status("running")
                        .startedAt(startedAt)
                        .calculatedAt(startedAt.plusMinutes(1))
                        .build())
                .kpis(List.of())
                .secondaryMetrics(List.of())
                .baselineComparison(List.of(AgentEvaluationPanelResponse.BaselineComparisonRowDto.builder()
                        .metricKey("matching_quality")
                        .label("Качество сопоставления")
                        .baselineValue(BigDecimal.valueOf(0.915))
                        .currentValue(BigDecimal.valueOf(0.842))
                        .absoluteDelta(BigDecimal.valueOf(-0.073))
                        .percentDelta(BigDecimal.valueOf(-7.3))
                        .source("baseline")
                        .build()))
                .qualityChecks(List.of())
                .artifacts(List.of())
                .runHistory(List.of())
                .failedAssertions(List.of())
                .recommendations(List.of())
                .build();
    }

    private RunInspectorResponse inspectorWithoutPipelineDetails(UUID runId, OffsetDateTime startedAt) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .status("running")
                        .operationalStatus("running")
                        .agentName("Аналитик требований")
                        .scenario("Сценарий_сопоставление_требований")
                        .modelName("gpt-4o")
                        .startedAt(startedAt)
                        .calculatedAt(startedAt.plusSeconds(30))
                        .build())
                .rawSignals(List.of(
                        signal("processed_items", 665),
                        signal("total_items", 1024),
                        signal("current_step_percent", 65)
                ))
                .derivedSignals(List.of())
                .traceEvents(List.of())
                .evidence(List.of())
                .triggeredChecks(List.of())
                .recommendations(List.of())
                .build();
    }

    private RunInspectorResponse.SignalValueDto signal(String code, Object value) {
        return signal(code, value, Map.of());
    }

    private RunInspectorResponse.SignalValueDto signal(String code, Object value, Map<String, Object> provenance) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .value(value)
                .numericValue(value instanceof BigDecimal decimal
                        ? decimal
                        : value instanceof Number number ? BigDecimal.valueOf(number.doubleValue()) : null)
                .signalType("raw")
                .source("test")
                .observedAt(OffsetDateTime.parse("2026-05-21T10:13:02Z"))
                .usedMetricCodes(List.of("run_monitoring"))
                .provenance(provenance)
                .build();
    }
}
