package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.FailureDiagnosticsRetryRequest;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsRetryResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.FailureDiagnosticsRetryService;
import com.svedentsov.qa.agentops.application.service.FailureDiagnosticsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FailureDiagnosticsControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private FailureDiagnosticsService diagnosticsService;
    @Mock
    private FailureDiagnosticsRetryService retryService;
    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(
                new FailureDiagnosticsController(diagnosticsService, retryService, permissionService)
        ).build();
    }

    @Test
    void shouldReturnFailureDiagnostics() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(diagnosticsService.getFailureDiagnostics(
                eq(runId),
                eq(modelVersionId),
                eq(projectId),
                eq("step-8"),
                eq(false)
        )).thenReturn(Mono.just(response(runId)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/failure-diagnostics")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .queryParam("selectedStepCode", "step-8")
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.resultSummary.stepsExecuted").isEqualTo(8)
                .jsonPath("$.failureReason.category").isEqualTo("policy_mismatch")
                .jsonPath("$.retryOptions.retryFrom[0].value").isEqualTo("failed_scenario");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldRetryRun() {
        UUID sourceRunId = UUID.randomUUID();
        UUID retryRunId = UUID.randomUUID();
        when(retryService.retry(eq(sourceRunId), any(FailureDiagnosticsRetryRequest.class)))
                .thenReturn(Mono.just(FailureDiagnosticsRetryResponse.builder()
                        .runId(retryRunId)
                        .status("queued")
                        .diagnosticsPath("/agentops/failure-diagnostics?runId=" + retryRunId)
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/retry", sourceRunId)
                .bodyValue(new FailureDiagnosticsRetryRequest("failed_scenario", "same_configuration", "tester"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(retryRunId.toString())
                .jsonPath("$.diagnosticsPath").isEqualTo("/agentops/failure-diagnostics?runId=" + retryRunId);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldReturnBadRequestForInvalidRetryMode() {
        UUID sourceRunId = UUID.randomUUID();
        when(retryService.retry(eq(sourceRunId), any(FailureDiagnosticsRetryRequest.class)))
                .thenReturn(Mono.error(new IllegalArgumentException("Неподдерживаемый режим повтора: experimental")));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/retry", sourceRunId)
                .bodyValue(new FailureDiagnosticsRetryRequest("failed_scenario", "experimental", "tester"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody().isEmpty();

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    private FailureDiagnosticsResponse response(UUID runId) {
        return FailureDiagnosticsResponse.builder()
                .header(FailureDiagnosticsResponse.HeaderDto.builder()
                        .runId(runId)
                        .displayRunId("TR-2025-05-15-00123")
                        .status("failed")
                        .verdict("failed")
                        .startedAt(OffsetDateTime.parse("2025-05-15T07:42:31Z"))
                        .durationMs(134_000L)
                        .build())
                .navigation(FailureDiagnosticsResponse.NavigationDto.builder()
                        .inspectorPath("/agentops/run-inspector?runId=" + runId)
                        .build())
                .testCase(FailureDiagnosticsResponse.TestCaseDto.builder()
                        .testCaseId("TC-10427")
                        .title("Refund Policy")
                        .riskTags(List.of("refund"))
                        .build())
                .resultSummary(FailureDiagnosticsResponse.ResultSummaryDto.builder()
                        .stepsExecuted(8)
                        .stepsTotal(10)
                        .assertionsPassed(2)
                        .assertionsFailed(1)
                        .assertionsTotal(3)
                        .scorePercent(BigDecimal.valueOf(62.5))
                        .severity("high")
                        .build())
                .failureReason(FailureDiagnosticsResponse.FailureReasonDto.builder()
                        .title("Incorrect refund eligibility")
                        .category("policy_mismatch")
                        .summary("Агент пропустил право на частичный возврат.")
                        .build())
                .status(FailureDiagnosticsResponse.StatusDto.builder()
                        .status("failed")
                        .firstFailure("Step 8")
                        .failedAssertions(List.of("refund_partial_usage"))
                        .badgeTone("danger")
                        .build())
                .failedStep(FailureDiagnosticsResponse.FailedStepDto.builder()
                        .stepCode("step-8")
                        .stepTitle("Check refund eligibility")
                        .traceRefs(List.of())
                        .build())
                .rootCause(FailureDiagnosticsResponse.RootCauseDto.builder()
                        .likelyRootCause("Outdated policy document.")
                        .contributingFactors(List.of())
                        .recommendations(List.of())
                        .retrievedDocuments(List.of())
                        .build())
                .logsTrace(FailureDiagnosticsResponse.LogsTraceDto.builder()
                        .lines(List.of())
                        .total(0)
                        .truncated(false)
                        .build())
                .stackTrace(FailureDiagnosticsResponse.StackTraceDto.builder()
                        .frames(List.of())
                        .available(false)
                        .build())
                .relatedFailures(List.of())
                .retryOptions(FailureDiagnosticsResponse.RetryOptionsDto.builder()
                        .retryFrom(List.of(FailureDiagnosticsResponse.OptionDto.builder()
                                .value("failed_scenario")
                                .label("Проваленный сценарий")
                                .disabled(false)
                                .build()))
                        .retryMode(List.of(FailureDiagnosticsResponse.OptionDto.builder()
                                .value("same_configuration")
                                .label("Та же конфигурация")
                                .disabled(false)
                                .build()))
                        .canRetry(true)
                        .build())
                .pageMeta(FailureDiagnosticsResponse.PageMetaDto.builder()
                        .generatedAt(OffsetDateTime.parse("2025-05-15T07:43:00Z"))
                        .warnings(List.of())
                        .build())
                .build();
    }
}
