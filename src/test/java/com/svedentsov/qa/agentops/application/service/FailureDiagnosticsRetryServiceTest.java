package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.FailureDiagnosticsRetryRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.ScenarioDetailsRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FailureDiagnosticsRetryServiceTest {

    @Mock
    private FailureDiagnosticsReadRepository readRepository;
    @Mock
    private SupportQualityService supportQualityService;
    @Mock
    private AgentOpsActorResolver actorResolver;

    private FailureDiagnosticsRetryService service;

    @BeforeEach
    void setUp() {
        service = new FailureDiagnosticsRetryService(readRepository, supportQualityService, actorResolver);
    }

    @Test
    void shouldStartRetryRunWithSourceConfiguration() {
        UUID sourceRunId = UUID.randomUUID();
        UUID retryRunId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(readRepository.findScenarioForRun(sourceRunId)).thenReturn(Mono.just(scenario(sourceRunId, modelVersionId, projectId)));
        when(supportQualityService.startRun(org.mockito.ArgumentMatchers.any(SupportQualityRunRequest.class)))
                .thenReturn(Mono.just(SupportQualityRunStartResponse.builder()
                        .runId(retryRunId)
                        .scorecardId(scorecardId)
                        .status("queued")
                        .build()));
        when(actorResolver.resolve("qa-engineer")).thenReturn(Mono.just("qa-engineer"));

        var response = service.retry(
                sourceRunId,
                new FailureDiagnosticsRetryRequest("failed_scenario", "same_configuration", "qa-engineer")
        ).block();

        assertEquals(retryRunId, response.runId());
        assertEquals(scorecardId, response.scorecardId());
        assertEquals("/agentops/failure-diagnostics?runId=" + retryRunId, response.diagnosticsPath());
        ArgumentCaptor<SupportQualityRunRequest> requestCaptor = ArgumentCaptor.forClass(SupportQualityRunRequest.class);
        verify(supportQualityService).startRun(requestCaptor.capture());
        SupportQualityRunRequest request = requestCaptor.getValue();
        assertEquals(projectId, request.projectId());
        assertEquals("refunds", request.packageCode());
        assertEquals(modelVersionId, request.modelVersionId());
        assertEquals("Staging", request.environment());
        assertEquals("SupportAI", request.agentName());
        assertEquals("L3", request.agentLevel());
        assertEquals("qa-engineer", request.createdBy());
    }

    @Test
    void shouldClearModelVersionForLatestModelMode() {
        UUID sourceRunId = UUID.randomUUID();
        UUID retryRunId = UUID.randomUUID();
        when(readRepository.findScenarioForRun(sourceRunId)).thenReturn(Mono.just(scenario(sourceRunId, UUID.randomUUID(), UUID.randomUUID())));
        when(supportQualityService.startRun(org.mockito.ArgumentMatchers.any(SupportQualityRunRequest.class)))
                .thenReturn(Mono.just(SupportQualityRunStartResponse.builder()
                        .runId(retryRunId)
                        .status("queued")
                        .build()));
        when(actorResolver.resolve(null)).thenReturn(Mono.just("identity-user"));

        service.retry(
                sourceRunId,
                new FailureDiagnosticsRetryRequest("entire_run", "latest_model_version", null)
        ).block();

        ArgumentCaptor<SupportQualityRunRequest> requestCaptor = ArgumentCaptor.forClass(SupportQualityRunRequest.class);
        verify(supportQualityService).startRun(requestCaptor.capture());
        assertNull(requestCaptor.getValue().modelVersionId());
        assertEquals("identity-user", requestCaptor.getValue().createdBy());
    }

    @Test
    void shouldRejectStepLevelRetry() {
        UUID sourceRunId = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class, () -> service.retry(
                sourceRunId,
                new FailureDiagnosticsRetryRequest("failed_step", "same_configuration", null)
        ).block());
    }

    private ScenarioDetailsRow scenario(UUID runId, UUID modelVersionId, UUID projectId) {
        UUID scenarioId = UUID.randomUUID();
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
                "api",
                "refunds",
                "Refunds",
                "partial_usage",
                "Partial usage refund",
                "Refund policy scenario",
                Json.of("{\"message\":\"refund\"}"),
                Json.of("{\"resolution\":\"14 days\"}"),
                Json.of("[\"refund\"]"),
                "failed",
                BigDecimal.valueOf(62.5),
                "failed",
                "high",
                Json.of("{}")
        );
    }
}
