package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.RunReviewDetailsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunReviewDetailsControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private RunReviewDetailsService reviewDetailsService;
    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new RunReviewDetailsController(reviewDetailsService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnRunReviewDetails() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(reviewDetailsService.getRunReviewDetails(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                eq("answer_accuracy"),
                eq("response"),
                eq(true)
        )).thenReturn(Mono.just(response(runId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/review-details")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("selectedMetricCode", "answer_accuracy")
                        .queryParam("selectedSignalCode", "response")
                        .queryParam("includeTracePayload", true)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.metrics[0].metricCode").isEqualTo("answer_accuracy")
                .jsonPath("$.scorePanel.hardGateViolations").isEqualTo(0)
                .jsonPath("$.reviewerNotes.decision").isEqualTo("PASS");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    private RunReviewDetailsResponse response(UUID runId) {
        return RunReviewDetailsResponse.builder()
                .header(RunReviewDetailsResponse.HeaderDto.builder()
                        .runId(runId)
                        .displayRunId(runId.toString())
                        .agentName("Support Resolution Agent")
                        .verdict("PASS")
                        .score(BigDecimal.valueOf(0.925))
                        .build())
                .tabs(List.of())
                .metrics(List.of(RunReviewDetailsResponse.MetricRowDto.builder()
                        .metricCode("answer_accuracy")
                        .metricName("Точность ответа")
                        .hardGate(true)
                        .thresholdPassed(true)
                        .evidenceCount(1)
                        .signalCodes(List.of("response"))
                        .build()))
                .scorePanel(RunReviewDetailsResponse.ScorePanelDto.builder()
                        .score(BigDecimal.valueOf(0.925))
                        .maxScore(BigDecimal.ONE)
                        .hardGatesPassed(1)
                        .hardGatesTotal(1)
                        .hardGateViolations(0)
                        .hardGateViolationDetails(List.of())
                        .reviewerDecision("PASS")
                        .build())
                .trace(List.of())
                .toolCalls(List.of())
                .output(RunReviewDetailsResponse.OutputDto.builder()
                        .inputPreview("refund")
                        .finalAnswer("approved")
                        .rawInput(Map.of())
                        .rawOutput(Map.of())
                        .dialogMessages(List.of())
                        .modelUsage(Map.of())
                        .build())
                .evidence(List.of())
                .reviewerNotes(RunReviewDetailsResponse.ReviewerNotesDto.builder()
                        .decision("PASS")
                        .usedMetricCodes(List.of())
                        .flags(List.of())
                        .provenance(Map.of())
                        .build())
                .linkedContext(RunReviewDetailsResponse.LinkedContextDto.builder()
                        .runId(runId)
                        .build())
                .pageMeta(RunReviewDetailsResponse.PageMetaDto.builder()
                        .metricCount(1)
                        .build())
                .build();
    }
}
