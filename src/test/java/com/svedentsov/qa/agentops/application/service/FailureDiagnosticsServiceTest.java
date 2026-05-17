package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.RelatedFailureRow;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.ScenarioDetailsRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FailureDiagnosticsServiceTest {

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private RunReviewDetailsService runReviewDetailsService;
    @Mock
    private AgentEvaluationPanelService evaluationPanelService;
    @Mock
    private FailureDiagnosticsReadRepository readRepository;

    private AgentOpsJsonService jsonService;
    private FailureDiagnosticsService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new FailureDiagnosticsService(
                runInspectorService,
                runReviewDetailsService,
                evaluationPanelService,
                readRepository,
                new FailureDiagnosticsDiffService(),
                new FailureDiagnosticsRootCauseService(),
                jsonService
        );
    }

    @Test
    void shouldAssembleDiagnosticsResponseFromExistingRunData() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID traceId = UUID.randomUUID();
        UUID relatedRunId = UUID.randomUUID();

        when(readRepository.findScenarioForRun(runId)).thenReturn(Mono.just(scenario(runId, scenarioId, modelVersionId, projectId)));
        when(runInspectorService.getRunInspector(eq(runId), eq(modelVersionId), eq(projectId), isNull(), isNull(), eq(true)))
                .thenReturn(Mono.just(inspector(runId, scorecardId, modelVersionId, projectId, traceId)));
        when(runReviewDetailsService.getRunReviewDetails(eq(runId), eq(modelVersionId), eq(projectId), isNull(), isNull(), eq(true)))
                .thenReturn(Mono.just(review(runId, scorecardId, modelVersionId, projectId)));
        when(evaluationPanelService.getPanel(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(true)
        )).thenReturn(Mono.just(panel(runId, scorecardId, modelVersionId, projectId)));
        when(readRepository.findRelatedFailures(
                eq(runId),
                eq(scenarioId),
                eq("policy_accuracy"),
                eq("refund_partial_usage"),
                eq(5)
        )).thenReturn(Flux.just(new RelatedFailureRow(
                relatedRunId,
                scenarioId,
                "refund_partial_usage",
                "Partial usage refund",
                "failed",
                "failed",
                "high",
                OffsetDateTime.parse("2025-05-14T07:42:31Z"),
                "Staging",
                "Incorrect refund eligibility"
        )));

        FailureDiagnosticsResponse response = service.getFailureDiagnostics(
                runId,
                modelVersionId,
                projectId,
                "step-8",
                false
        ).block();

        assertEquals(runId, response.header().runId());
        assertEquals(projectId, response.header().projectId());
        assertEquals(modelVersionId, response.header().modelVersionId());
        assertEquals("Staging", response.header().environment());
        assertEquals("TC-10427", response.testCase().testCaseId());
        assertEquals("policy_mismatch", response.failureReason().category());
        assertEquals("step-8", response.failedStep().stepCode());
        assertEquals("Ожидаемый результат", response.failedStep().expected().title());
        assertTrue(response.failedStep().diff().chunks().stream().anyMatch(chunk -> "added".equals(chunk.type())));
        assertEquals("AssertionError", response.stackTrace().errorType());
        assertTrue(response.stackTrace().available());
        assertEquals(1, response.logsTrace().total());
        assertEquals(1, response.relatedFailures().size());
        assertTrue(response.retryOptions().canRetry());
        assertFalse(response.pageMeta().includeTracePayload());
    }

    private ScenarioDetailsRow scenario(UUID runId, UUID scenarioId, UUID modelVersionId, UUID projectId) {
        return new ScenarioDetailsRow(
                runId,
                UUID.randomUUID(),
                scenarioId,
                UUID.randomUUID(),
                modelVersionId,
                projectId,
                "Staging",
                "SupportAI",
                "L3",
                "en-US",
                "gpt-4.1",
                BigDecimal.valueOf(0.2),
                "failed",
                BigDecimal.valueOf(62.5),
                "failed",
                OffsetDateTime.parse("2025-05-15T07:42:31Z"),
                OffsetDateTime.parse("2025-05-15T07:44:45Z"),
                "API",
                "support_refunds",
                "Support Refunds",
                "TC-10427",
                "Refund Policy - Complex Scenario",
                "User asks about refund policy for a partially used subscription.",
                jsonService.toJson(Map.of("message", "I used the premium plan for 7 days. Am I eligible for a refund?")),
                jsonService.toJson(Map.of("expectedAnswer", "Yes. You are eligible for a prorated refund within 14 days of purchase.")),
                Json.of("[\"refund\"]"),
                "failed",
                BigDecimal.valueOf(62.5),
                "failed",
                "high",
                jsonService.toJson(Map.of(
                        "agentResult", Map.of(
                                "summary", "Refunds are only available if you cancel within 7 days of purchase.",
                                "details", Map.of("response", "Refunds are only available if you cancel within 7 days of purchase.")
                        )
                ))
        );
    }

    private RunInspectorResponse inspector(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId, UUID traceId) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .status("failed")
                        .verdict("failed")
                        .agentName("SupportAI")
                        .agentLevel("L3")
                        .scenario("Refund Policy - Complex Scenario")
                        .modelName("gpt-4.1")
                        .environment("Staging")
                        .startedAt(OffsetDateTime.parse("2025-05-15T07:42:31Z"))
                        .durationMs(134_000L)
                        .adjustedScore(BigDecimal.valueOf(62.5))
                        .build())
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(traceId)
                        .eventType("step-8")
                        .name("Check refund eligibility")
                        .status("failed")
                        .startedAt(OffsetDateTime.parse("2025-05-15T07:42:50Z"))
                        .offsetMs(19_000L)
                        .durationMs(420L)
                        .payload(Map.of(
                                "errorType", "AssertionError",
                                "errorMessage", "Expected partial usage eligibility.",
                                "stackTrace", List.of("validators.ResponseValidator.validate(ResponseValidator.java:45)"),
                                "retrievedDocuments", List.of(Map.of(
                                        "documentId", "policy_v1.8",
                                        "status", "deprecated",
                                        "similarityScore", 0.83
                                ))
                        ))
                        .build()))
                .triggeredChecks(List.of())
                .toolCalls(List.of())
                .missingSignals(List.of())
                .recommendations(List.of())
                .build();
    }

    private RunReviewDetailsResponse review(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId) {
        return RunReviewDetailsResponse.builder()
                .header(RunReviewDetailsResponse.HeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .status("failed")
                        .score(BigDecimal.valueOf(62.5))
                        .build())
                .scorePanel(RunReviewDetailsResponse.ScorePanelDto.builder()
                        .hardGatesTotal(0)
                        .hardGateViolations(0)
                        .hardGateViolationDetails(List.of())
                        .build())
                .output(RunReviewDetailsResponse.OutputDto.builder()
                        .rawOutput(Map.of("response", "Refunds are only available if you cancel within 7 days of purchase."))
                        .build())
                .trace(List.of())
                .toolCalls(List.of())
                .metrics(List.of())
                .evidence(List.of())
                .tabs(List.of())
                .build();
    }

    private AgentEvaluationPanelResponse panel(UUID runId, UUID scorecardId, UUID modelVersionId, UUID projectId) {
        return AgentEvaluationPanelResponse.builder()
                .header(AgentEvaluationPanelResponse.HeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .modelVersionId(modelVersionId)
                        .projectId(projectId)
                        .build())
                .failedAssertions(List.of(AgentEvaluationPanelResponse.FailedAssertionDto.builder()
                        .code("refund_partial_usage")
                        .title("Response should include eligibility for partial usage within 14 days.")
                        .source("assertion")
                        .severity("high")
                        .status("failed")
                        .expectedValue("Yes. You are eligible for a prorated refund within 14 days of purchase.")
                        .actualValue("Refunds are only available if you cancel within 7 days of purchase.")
                        .scenarioCode("TC-10427")
                        .metricCode("policy_accuracy")
                        .signalCode("response")
                        .build()))
                .build();
    }
}
