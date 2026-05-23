package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RunToScenarioDraftRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsRunScenarioDraftServiceTest {

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private AgentEvaluationPanelService evaluationPanelService;
    @Mock
    private AgentOpsScenarioBuilderService scenarioBuilderService;
    @Mock
    private AgentOpsActorResolver actorResolver;

    private AgentOpsRunScenarioDraftService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsRunScenarioDraftService(
                runInspectorService,
                evaluationPanelService,
                scenarioBuilderService,
                actorResolver
        );
    }

    @Test
    void shouldCreateScenarioDraftFromRealRunInspectorData() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID draftId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:13:02Z");
        when(runInspectorService.getRunInspector(eq(runId), isNull(), eq(projectId), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.just(inspector(runId, projectId, scorecardId, startedAt)));
        when(evaluationPanelService.getPanel(eq(runId), isNull(), eq(projectId), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.error(new IllegalStateException("panel unavailable")));
        when(scenarioBuilderService.createDraft(any(ScenarioBuilderDraftRequest.class)))
                .thenReturn(Mono.just(ScenarioBuilderDraftResponse.builder()
                        .draftId(draftId)
                        .projectId(projectId)
                        .status("READY")
                        .validation(ScenarioBuilderDraftResponse.ValidationDto.builder()
                                .valid(true)
                                .errors(List.of())
                                .warnings(List.of())
                                .build())
                        .build()));
        when(actorResolver.resolve("qa-lead")).thenReturn(Mono.just("qa-lead"));

        StepVerifier.create(service.createDraft(runId, RunToScenarioDraftRequest.builder()
                        .projectId(projectId)
                        .createdBy("qa-lead")
                        .labels(Map.of("suite", "regression"))
                        .build()))
                .assertNext(response -> {
                    assertEquals(runId, response.sourceRunId());
                    assertEquals(scorecardId, response.scorecardId());
                    assertEquals(draftId, response.draft().draftId());
                    assertEquals(1, response.failedMetrics().size());
                    assertEquals("matching_quality", response.failedMetrics().get(0).code());
                    assertEquals(1, response.traceEventCount());
                    assertTrue(String.valueOf(response.promotionContext().get("scenarioBuilderPath")).contains(draftId.toString()));
                })
                .verifyComplete();

        ArgumentCaptor<ScenarioBuilderDraftRequest> requestCaptor = ArgumentCaptor.forClass(ScenarioBuilderDraftRequest.class);
        verify(scenarioBuilderService).createDraft(requestCaptor.capture());
        ScenarioBuilderDraftRequest draftRequest = requestCaptor.getValue();
        assertEquals(projectId, draftRequest.projectId());
        assertEquals("regression", draftRequest.checkType());
        assertEquals("Аналитик требований", draftRequest.agentId());
        assertEquals("gpt-4o-mini", draftRequest.modelId());
        assertEquals("prompt_v12", draftRequest.promptVersionId());
        assertEquals("qa-lead", draftRequest.createdBy());
        assertFalse(draftRequest.compareWithBaseline());
        assertEquals(1, draftRequest.traceCheckConfig().get("eventCount"));
        assertTrue(String.valueOf(draftRequest.successCriteria()).contains("matching_quality"));
        assertTrue(String.valueOf(draftRequest.pipelineConfig().get("sourceRunId")).contains(runId.toString()));
    }

    private RunInspectorResponse inspector(UUID runId, UUID projectId, UUID scorecardId, OffsetDateTime startedAt) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .projectId(projectId)
                        .scorecardId(scorecardId)
                        .status("failed")
                        .operationalStatus("blocked")
                        .agentName("Аналитик требований")
                        .agentLevel("L3")
                        .scenario("Сценарий сопоставления требований")
                        .modelName("gpt-4o-mini")
                        .startedAt(startedAt)
                        .durationMs(151000L)
                        .totalTokens(1200)
                        .totalScore(BigDecimal.valueOf(0.74))
                        .verdict("violations")
                        .build())
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(UUID.randomUUID())
                        .traceId("trace-1")
                        .spanId("span-1")
                        .eventType("agent_output")
                        .name("Ответ агента")
                        .status("completed")
                        .startedAt(startedAt.plusSeconds(10))
                        .modelName("gpt-4o-mini")
                        .promptVersionId("prompt_v12")
                        .build()))
                .rawSignals(List.of(RunInspectorResponse.SignalValueDto.builder()
                        .code("matching_quality")
                        .displayName("Качество сопоставления")
                        .value(BigDecimal.valueOf(0.74))
                        .numericValue(BigDecimal.valueOf(0.74))
                        .source("runtime")
                        .observedAt(startedAt.plusSeconds(20))
                        .build()))
                .derivedSignals(List.of())
                .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricCode("matching_quality")
                        .metricName("Качество сопоставления")
                        .normalizedScore(BigDecimal.valueOf(0.74))
                        .status("failed")
                        .missingDataReason("score ниже hard gate")
                        .provenance(Map.of("hardGate", true, "reason", "ниже порога"))
                        .build()))
                .evidence(List.of())
                .missingSignals(List.of())
                .suspiciousValues(List.of())
                .anomalies(List.of())
                .build();
    }
}
