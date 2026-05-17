package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailureDiagnosticsRootCauseServiceTest {

    private final FailureDiagnosticsRootCauseService service = new FailureDiagnosticsRootCauseService();

    @Test
    void shouldPreferDeprecatedRetrievedDocumentAsPolicyRootCause() {
        UUID traceId = UUID.randomUUID();
        FailureDiagnosticsResponse.RootCauseDto rootCause = service.buildRootCause(
                policyMismatch(),
                inspectorWithTrace(traceId, Map.of(
                        "retrievedDocuments", List.of(Map.of(
                                "documentId", "policy_v1.8",
                                "title", "Refund policy",
                                "status", "deprecated",
                                "similarityScore", 0.86
                        ))
                ))
        );

        assertEquals("Агент, вероятно, опирался на устаревший источник знаний.", rootCause.likelyRootCause());
        assertEquals("high", rootCause.confidence());
        assertTrue(rootCause.contributingFactors().stream().anyMatch(factor -> "deprecated_document".equals(factor.code())));
        assertTrue(rootCause.recommendations().stream().anyMatch(recommendation -> "demote_deprecated_documents".equals(recommendation.code())));
        assertEquals(traceId, rootCause.retrievedDocuments().getFirst().traceEventId());
    }

    @Test
    void shouldDetectLowSimilarityAndMissingSignal() {
        FailureDiagnosticsResponse.RootCauseDto rootCause = service.buildRootCause(
                FailureDiagnosticsResponse.FailureReasonDto.builder()
                        .title("Retrieval confidence is low")
                        .category("retrieval_failure")
                        .metricCode("retrieval_quality")
                        .signalCode("retrieved_documents")
                        .build(),
                RunInspectorResponse.builder()
                        .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                                .id(UUID.randomUUID())
                                .eventType("retrieval")
                                .status("success")
                                .startedAt(OffsetDateTime.parse("2025-05-15T07:42:31Z"))
                                .payload(Map.of("documents", List.of(Map.of(
                                        "id", "kb-42",
                                        "status", "active",
                                        "score", BigDecimal.valueOf(0.37)
                                ))))
                                .build()))
                        .missingSignals(List.of(RunInspectorResponse.MissingSignalDto.builder()
                                .signalCode("retrieval_rerank_score")
                                .displayName("Rerank score")
                                .reason("Signal was not captured.")
                                .delayed(false)
                                .build()))
                        .triggeredChecks(List.of())
                        .toolCalls(List.of())
                        .recommendations(List.of())
                        .build()
        );

        assertEquals("Агент, вероятно, не смог получить достаточно релевантные доказательства для сценария.", rootCause.likelyRootCause());
        assertTrue(rootCause.contributingFactors().stream().anyMatch(factor -> "low_similarity".equals(factor.code())));
        assertTrue(rootCause.contributingFactors().stream().anyMatch(factor -> "missing_signal".equals(factor.code())));
        assertTrue(rootCause.recommendations().stream().anyMatch(recommendation -> "raise_retrieval_confidence".equals(recommendation.code())));
    }

    @Test
    void shouldDetectToolFailureAndTriggeredCheck() {
        FailureDiagnosticsResponse.RootCauseDto rootCause = service.buildRootCause(
                FailureDiagnosticsResponse.FailureReasonDto.builder()
                        .title("Tool failed")
                        .category("tool_failure")
                        .metricCode("tool_success")
                        .build(),
                RunInspectorResponse.builder()
                        .traceEvents(List.of())
                        .missingSignals(List.of())
                        .triggeredChecks(List.of(RunInspectorResponse.TriggeredCheckDto.builder()
                                .code("check_tool_result")
                                .name("Tool result validation")
                                .status("failed")
                                .severity("high")
                                .description("Tool returned an invalid payload.")
                                .metricCode("tool_success")
                                .build()))
                        .toolCalls(List.of(RunInspectorResponse.ToolCallDto.builder()
                                .id(UUID.randomUUID())
                                .name("policy_lookup")
                                .status("error")
                                .errorMessage("Timeout from policy service")
                                .build()))
                        .recommendations(List.of())
                        .build()
        );

        assertEquals("Инструмент или downstream-шаг выполнения завершился ошибкой.", rootCause.likelyRootCause());
        assertTrue(rootCause.contributingFactors().stream().anyMatch(factor -> "tool_failure".equals(factor.code())));
        assertTrue(rootCause.contributingFactors().stream().anyMatch(factor -> "triggered_check".equals(factor.code())));
    }

    private FailureDiagnosticsResponse.FailureReasonDto policyMismatch() {
        return FailureDiagnosticsResponse.FailureReasonDto.builder()
                .title("Incorrect refund eligibility")
                .summary("The response contradicted refund policy.")
                .category("policy_mismatch")
                .metricCode("policy_accuracy")
                .signalCode("response")
                .build();
    }

    private RunInspectorResponse inspectorWithTrace(UUID traceId, Map<String, Object> payload) {
        return RunInspectorResponse.builder()
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(traceId)
                        .eventType("retrieval")
                        .status("success")
                        .startedAt(OffsetDateTime.parse("2025-05-15T07:42:31Z"))
                        .payload(payload)
                        .build()))
                .missingSignals(List.of())
                .triggeredChecks(List.of())
                .toolCalls(List.of())
                .recommendations(List.of())
                .build();
    }
}
