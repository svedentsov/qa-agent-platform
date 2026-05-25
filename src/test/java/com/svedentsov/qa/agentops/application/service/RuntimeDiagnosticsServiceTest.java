package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RuntimeDiagnosticsRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.RuntimeDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuntimeDiagnosticsServiceTest {

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private RunMonitoringService runMonitoringService;
    @Mock
    private FailureDiagnosticsService failureDiagnosticsService;
    @Mock
    private AgentOpsScenarioBuilderService scenarioBuilderService;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    private RuntimeDiagnosticsService service;

    @BeforeEach
    void setUp() {
        service = new RuntimeDiagnosticsService(
                runInspectorService,
                runMonitoringService,
                failureDiagnosticsService,
                scenarioBuilderService,
                scorecardRepository,
                new RuntimeDiagnosticsPayloadSanitizer()
        );
    }

    @Test
    void shouldAggregateScenarioTimelineAndFilterEventsWithoutRawPayload() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID baselineRunId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 5, 24, 10, 24, 18, 0, ZoneOffset.UTC);
        RunInspectorResponse inspector = inspector(runId, modelVersionId, projectId, startedAt);
        RunMonitoringResponse monitoring = monitoring(runId, startedAt, true);
        List<ScenarioBuilderPipelineStepResponse> steps = scenarioSteps(runId, startedAt);

        when(runInspectorService.getRunInspector(runId, modelVersionId, projectId, null, null, false))
                .thenReturn(Mono.just(inspector));
        when(runMonitoringService.getSnapshot(runId, modelVersionId, projectId)).thenReturn(Mono.just(monitoring));
        when(scenarioBuilderService.getRunSteps(runId)).thenReturn(Mono.just(steps));
        when(scorecardRepository.findRecentComparable(projectId, modelVersionId, "SupportAgent", null, 9))
                .thenReturn(Flux.just(scorecard(UUID.randomUUID(), baselineRunId, projectId, modelVersionId, "SupportAgent", startedAt.minusDays(1), BigDecimal.valueOf(86.2))));

        RuntimeDiagnosticsRequest request = RuntimeDiagnosticsRequest.builder()
                .modelVersionId(modelVersionId)
                .projectId(projectId)
                .baselineRunId(baselineRunId)
                .includeTracePayload(false)
                .eventSource("agent.runtime")
                .eventStatus("ERROR")
                .search("payment")
                .page(0)
                .size(10)
                .sort("occurredAt,asc")
                .build();

        RuntimeDiagnosticsResponse response = service.getRuntimeDiagnostics(runId, request).block();

        assertNotNull(response);
        assertEquals(runId, response.header().runId());
        assertEquals("SupportAgent", response.header().agentName());
        assertEquals("staging", response.header().environment());
        assertEquals(baselineRunId, response.header().baselineRunId());
        assertEquals("Тестирование AI-агентов", response.breadcrumbs().getFirst().label());

        assertEquals(3, response.planFact().steps().size());
        RuntimeDiagnosticsResponse.TimelineStepDto failedStep = response.planFact().steps().get(1);
        assertEquals("tool_call", failedStep.stepKey());
        assertEquals("ERROR", failedStep.status());
        assertEquals("danger", failedStep.severity());
        RuntimeDiagnosticsResponse.TimelineStepDto missingStep = response.planFact().steps().get(2);
        assertEquals("MISSING", missingStep.status());
        assertEquals(List.of("artifacts.saved"), missingStep.missingEventTypes());

        assertEquals(1, response.events().pagination().totalElements());
        RuntimeDiagnosticsResponse.EventRowDto event = response.events().rows().getFirst();
        assertEquals("tool.error", event.eventType());
        assertEquals("ERROR", event.payloadStatus());
        assertEquals("agent.runtime", event.source());
        assertFalse(event.expandable());
        assertTrue(event.payload().isEmpty());
        assertTrue(event.payloadSummary().contains("502"));

        assertEquals("pass", response.qualityGate().status());
        assertEquals(BigDecimal.valueOf(92.4), response.qualityGate().score());
        assertNotNull(response.insights());
        assertEquals(1, response.insights().baselineDeltas().size());
        assertEquals("qualityScore", response.insights().baselineDeltas().getFirst().key());
        assertNotNull(response.insights().rootCause());
        assertEquals("first-error-event", response.insights().rootCause().code());
        assertEquals(2, response.charts().qualityTrend().points().size());
        assertEquals("history", response.charts().qualityTrend().points().getFirst().metadata().get("series"));
        assertEquals("current", response.charts().qualityTrend().points().get(1).metadata().get("series"));
        assertTrue(response.actions().primary().stream().noneMatch(action -> containsDataTransferAction(action.label())));
        assertTrue(response.actions().primary().stream()
                .filter(action -> "compareBaseline".equals(action.key()))
                .findFirst()
                .orElseThrow()
                .enabled());
        assertTrue(response.pageState().streamRecommended());

        verify(runInspectorService).getRunInspector(runId, modelVersionId, projectId, null, null, false);
        verify(runMonitoringService).getSnapshot(runId, modelVersionId, projectId);
        verify(scenarioBuilderService).getRunSteps(runId);
        verifyNoInteractions(failureDiagnosticsService);
    }

    @Test
    void shouldIncludePayloadAndNormalizePagingWhenRequested() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.of(2026, 5, 24, 10, 24, 18, 0, ZoneOffset.UTC);
        RunInspectorResponse inspector = inspector(runId, null, null, startedAt);

        when(runInspectorService.getRunInspector(runId, null, null, null, null, true)).thenReturn(Mono.just(inspector));
        when(runMonitoringService.getSnapshot(runId, null, null)).thenReturn(Mono.just(monitoring(runId, startedAt, false)));
        when(scenarioBuilderService.getRunSteps(runId)).thenReturn(Mono.just(List.of()));
        when(scorecardRepository.findRecentComparable(null, null, "SupportAgent", null, 9)).thenReturn(Flux.empty());

        RuntimeDiagnosticsRequest request = RuntimeDiagnosticsRequest.builder()
                .includeTracePayload(true)
                .eventStatus("OK")
                .page(-3)
                .size(500)
                .sort("occurredAt,desc")
                .build();

        RuntimeDiagnosticsResponse response = service.getRuntimeDiagnostics(runId, request).block();

        assertNotNull(response);
        assertEquals(0, response.events().pagination().page());
        assertEquals(100, response.events().pagination().size());
        assertEquals(2, response.events().pagination().totalElements());
        assertEquals("llm.response", response.events().rows().getFirst().eventType());
        assertTrue(response.events().rows().getFirst().expandable());
        assertEquals("ответ модели", response.events().rows().getFirst().payload().get("message"));
        assertEquals("***", response.events().rows().getFirst().payload().get("apiToken"));
        assertTrue(response.events().rows().getFirst().maskedPayload());
        assertTrue(response.events().rows().getFirst().redactedFields().contains("apiToken"));

        verify(runInspectorService).getRunInspector(runId, null, null, null, null, true);
    }

    private RunInspectorResponse inspector(UUID runId, UUID modelVersionId, UUID projectId, OffsetDateTime startedAt) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .status("completed")
                        .startedAt(startedAt)
                        .durationMs(152_841L)
                        .agentName("SupportAgent")
                        .scenario("Проверка возврата")
                        .modelName("gpt-4.1")
                        .environment("staging")
                        .costUsd(BigDecimal.valueOf(0.4821))
                        .totalTokens(128_742)
                        .inputTokens(87_301)
                        .outputTokens(41_441)
                        .totalScore(BigDecimal.valueOf(92.4))
                        .adjustedScore(BigDecimal.valueOf(92.4))
                        .verdict("pass")
                        .build())
                .traceEvents(List.of(
                        traceEvent(startedAt.plus(Duration.ofMillis(123)), "draft.saved", "Черновик сохранен", "success", "orchestrator", null, 123L, Map.of("message", "черновик сохранен")),
                        traceEvent(startedAt.plus(Duration.ofMillis(2_100)), "tool.error", "Ошибка списания платежа", "failed", "agent.runtime", "502 Bad Gateway", 812L, Map.of("message", "платеж не выполнен")),
                        traceEvent(startedAt.plus(Duration.ofMillis(4_500)), "llm.response", "Ответ модели", "success", "agent.runtime", null, 1_600L, Map.of("message", "ответ модели", "apiToken", "secret-value"))
                ))
                .rawSignals(List.of(signal("latency_ms"), signal("tool_status")))
                .derivedSignals(List.of(signal("quality_score")))
                .missingSignals(List.of())
                .triggeredChecks(List.of(
                        RunInspectorResponse.TriggeredCheckDto.builder()
                                .code("QG-001")
                                .name("Полнота трассы ≥ 95%")
                                .source("quality_gate")
                                .severity("low")
                                .status("pass")
                                .actualValue("100%")
                                .expectedValue("≥ 95%")
                                .build()))
                .metricsImpact(List.of(
                        RunInspectorResponse.MetricImpactDto.builder()
                                .metricCode("latency")
                                .metricName("Latency")
                                .normalizedScore(BigDecimal.valueOf(91))
                                .status("pass")
                                .build()))
                .evidence(List.of())
                .recommendations(List.of())
                .build();
    }

    private RunInspectorResponse.TraceEventDto traceEvent(
            OffsetDateTime startedAt,
            String eventType,
            String name,
            String status,
            String agentName,
            String errorType,
            long durationMs,
            Map<String, Object> payload
    ) {
        return RunInspectorResponse.TraceEventDto.builder()
                .id(UUID.randomUUID())
                .traceId("trace-" + eventType)
                .spanId("span-" + eventType)
                .eventType(eventType)
                .name(name)
                .status(status)
                .startedAt(startedAt)
                .completedAt(startedAt.plusNanos(durationMs * 1_000_000))
                .durationMs(durationMs)
                .agentName(agentName)
                .toolName(eventType.startsWith("tool") ? "charge_payment" : null)
                .modelName(eventType.startsWith("llm") ? "gpt-4.1" : null)
                .errorType(errorType)
                .payload(payload)
                .build();
    }

    private AgentOpsScorecard scorecard(
            UUID id,
            UUID runId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            OffsetDateTime calculatedAt,
            BigDecimal totalScore
    ) {
        return AgentOpsScorecard.builder()
                .id(id)
                .runId(runId)
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .agentName(agentName)
                .calculatedAt(calculatedAt)
                .totalScore(totalScore)
                .verdict("pass")
                .build();
    }

    private RunInspectorResponse.SignalValueDto signal(String code) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .displayName(code)
                .qualityStatus("OK")
                .build();
    }

    private RunMonitoringResponse monitoring(UUID runId, OffsetDateTime startedAt, boolean streamRecommended) {
        return RunMonitoringResponse.builder()
                .header(RunMonitoringResponse.HeaderDto.builder()
                        .runId(runId)
                        .title("Проверка возврата")
                        .status("completed")
                        .active(false)
                        .startedAt(startedAt)
                        .updatedAt(startedAt.plusSeconds(152))
                        .build())
                .pipelineComparison(RunMonitoringResponse.PipelineComparisonDto.builder()
                        .plannedSteps(3)
                        .observedSteps(2)
                        .completedSteps(2)
                        .missingSteps(1)
                        .completenessPercent(98)
                        .tone("success")
                        .items(List.of())
                        .build())
                .pageState(RunMonitoringResponse.PageStateDto.builder()
                        .generatedAt(startedAt.plusSeconds(153))
                        .terminal(true)
                        .streamRecommended(streamRecommended)
                        .warnings(List.of())
                        .build())
                .build();
    }

    private List<ScenarioBuilderPipelineStepResponse> scenarioSteps(UUID runId, OffsetDateTime startedAt) {
        return List.of(
                scenarioStep(runId, "draft_saved", 1, "Черновик сохранен", "COMPLETED", startedAt.plus(Duration.ofMillis(123)), 123L, List.of("draft.saved"), List.of("draft.saved"), List.of(), true, null),
                scenarioStep(runId, "tool_call", 2, "Вызов инструмента", "FAILED", startedAt.plus(Duration.ofMillis(2_100)), 812L, List.of("tool.error"), List.of("tool.error"), List.of(), true, "502 Bad Gateway"),
                scenarioStep(runId, "artifacts", 3, "Артефакты сохранены", "PENDING", null, null, List.of("artifacts.saved"), List.of(), List.of("artifacts.saved"), false, null)
        );
    }

    private ScenarioBuilderPipelineStepResponse scenarioStep(
            UUID runId,
            String key,
            int order,
            String title,
            String status,
            OffsetDateTime startedAt,
            Long durationMs,
            List<String> expectedEvents,
            List<String> actualEvents,
            List<String> missingEvents,
            boolean required,
            String errorMessage
    ) {
        return ScenarioBuilderPipelineStepResponse.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .stepKey(key)
                .order(order)
                .title(title)
                .status(status)
                .startedAt(startedAt)
                .finishedAt(startedAt == null || durationMs == null ? null : startedAt.plusNanos(durationMs * 1_000_000))
                .durationMs(durationMs)
                .expectedEventTypes(expectedEvents)
                .actualEventTypes(actualEvents)
                .missingEventTypes(missingEvents)
                .required(required)
                .errorMessage(errorMessage)
                .build();
    }

    private boolean containsDataTransferAction(String label) {
        String value = label == null ? "" : label.toLowerCase();
        return value.contains("экспорт")
                || value.contains("импорт")
                || value.contains("export")
                || value.contains("import")
                || value.contains("download")
                || value.contains("upload");
    }
}
