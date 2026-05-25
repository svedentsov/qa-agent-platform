package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunToScenarioDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringDecisionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringRecentRunsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunToScenarioDraftResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsRunScenarioDraftService;
import com.svedentsov.qa.agentops.application.service.RunMonitoringService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunMonitoringControllerTest {

    private WebTestClient webTestClient;
    private RunMonitoringController controller;

    @Mock
    private RunMonitoringService monitoringService;

    @Mock
    private AgentOpsRunScenarioDraftService runScenarioDraftService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        controller = new RunMonitoringController(monitoringService, runScenarioDraftService, permissionService);
        webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnMonitoringSnapshot() {
        UUID runId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(monitoringService.getSnapshot(eq(runId), eq(modelVersionId), eq(projectId)))
                .thenReturn(Mono.just(snapshot(runId, true)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/monitoring")
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("projectId", projectId)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.header.runId").isEqualTo(runId.toString())
                .jsonPath("$.header.status").isEqualTo("running")
                .jsonPath("$.currentTask.progressPercent").isEqualTo(65)
                .jsonPath("$.actions.pause.enabled").isEqualTo(false)
                .jsonPath("$.actions.approve.enabled").isEqualTo(false);

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnRecentMonitoringRuns() {
        UUID runId = UUID.randomUUID();
        when(monitoringService.listRecentRuns(isNull(), eq(12)))
                .thenReturn(Mono.just(RunMonitoringRecentRunsResponse.builder()
                        .runs(List.of(RunMonitoringRecentRunsResponse.RecentRunDto.builder()
                                .runId(runId)
                                .title("Аналитик требований")
                                .status("running")
                                .statusLabel("Прогон выполняется")
                                .tone("info")
                                .active(true)
                                .monitoringPath("/agentops/runs/" + runId + "/monitoring")
                                .build()))
                        .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/runs/monitoring/recent")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runs[0].runId").isEqualTo(runId.toString())
                .jsonPath("$.runs[0].monitoringPath").isEqualTo("/agentops/runs/" + runId + "/monitoring");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldStreamSingleTerminalSnapshot() {
        UUID runId = UUID.randomUUID();
        when(monitoringService.getSnapshot(eq(runId), isNull(), isNull()))
                .thenReturn(Mono.just(snapshot(runId, false)));

        var result = webTestClient.get()
                .uri("/api/v1/agentops/runs/{runId}/monitoring/stream", runId)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .returnResult(RunMonitoringResponse.class);

        StepVerifier.create(result.getResponseBody())
                .assertNext(response -> {
                    assertEquals(runId, response.header().runId());
                    assertEquals("completed", response.header().status());
                })
                .verifyComplete();
    }

    @Test
    void shouldEmitErrorEventWhenStreamSnapshotFails() {
        UUID runId = UUID.randomUUID();
        when(monitoringService.getSnapshot(eq(runId), isNull(), isNull()))
                .thenReturn(Mono.error(new IllegalStateException("Снимок недоступен")));

        StepVerifier.create(controller.streamMonitoringSnapshots(runId, null, null))
                .assertNext(event -> {
                    assertEquals("run-monitoring-error", event.event());
                    assertEquals("Снимок недоступен", event.comment());
                })
                .verifyComplete();
    }

    @Test
    void shouldSubmitMonitoringDecision() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime reviewedAt = OffsetDateTime.parse("2026-05-21T10:30:00Z");
        RunMonitoringDecisionRequest request = RunMonitoringDecisionRequest.builder()
                .decision("approve")
                .comment("Готово к приемке")
                .score(BigDecimal.valueOf(0.84))
                .reviewerId("qa-lead")
                .reviewedAt(reviewedAt)
                .build();
        when(monitoringService.submitDecision(eq(runId), any(RunMonitoringDecisionRequest.class)))
                .thenReturn(Mono.just(RunMonitoringDecisionResponse.builder()
                        .runId(runId)
                        .decision("accepted")
                        .score(BigDecimal.valueOf(0.84))
                        .reviewerId("qa-lead")
                        .reviewedAt(reviewedAt)
                        .qualityStatus("high")
                        .recordedSignals(List.of("reviewer_decision"))
                        .recordedAt(reviewedAt)
                        .status("recorded")
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/monitoring/decision", runId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.decision").isEqualTo("accepted")
                .jsonPath("$.status").isEqualTo("recorded");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldSubmitMonitoringAction() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime recordedAt = OffsetDateTime.parse("2026-05-21T10:31:00Z");
        when(monitoringService.submitAction(eq(runId), any(RunMonitoringActionRequest.class)))
                .thenReturn(Mono.just(RunMonitoringActionResponse.builder()
                        .runId(runId)
                        .action("pause")
                        .status("paused")
                        .statusLabel("На паузе")
                        .message("Прогон поставлен на паузу.")
                        .recordedAt(recordedAt)
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/monitoring/actions", runId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(RunMonitoringActionRequest.builder()
                        .action("pause")
                        .comment("Остановить перед следующим сценарием")
                        .actorId("qa-lead")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.action").isEqualTo("pause")
                .jsonPath("$.status").isEqualTo("paused");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldCreateScenarioDraftFromRun() {
        UUID runId = UUID.randomUUID();
        UUID draftId = UUID.randomUUID();
        when(runScenarioDraftService.createDraft(eq(runId), any(RunToScenarioDraftRequest.class)))
                .thenReturn(Mono.just(RunToScenarioDraftResponse.builder()
                        .sourceRunId(runId)
                        .draft(ScenarioBuilderDraftResponse.builder()
                                .draftId(draftId)
                                .status("READY")
                                .build())
                        .failedMetrics(List.of())
                        .traceEventCount(3)
                        .promotionContext(Map.of("scenarioBuilderPath", "/ai-agent-testing/scenarios/new?draftId=" + draftId))
                        .createdAt(OffsetDateTime.parse("2026-05-21T10:30:00Z"))
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/scenario-drafts", runId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(RunToScenarioDraftRequest.builder()
                        .projectId(UUID.randomUUID())
                        .checkType("regression")
                        .createdBy("qa-lead")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.sourceRunId").isEqualTo(runId.toString())
                .jsonPath("$.draft.draftId").isEqualTo(draftId.toString())
                .jsonPath("$.traceEventCount").isEqualTo(3);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }

    @Test
    void shouldReturnBadRequestForInvalidDecision() {
        UUID runId = UUID.randomUUID();
        when(monitoringService.submitDecision(eq(runId), any(RunMonitoringDecisionRequest.class)))
                .thenReturn(Mono.error(new IllegalArgumentException("Неподдерживаемое решение мониторинга")));

        webTestClient.post()
                .uri("/api/v1/agentops/runs/{runId}/monitoring/decision", runId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(RunMonitoringDecisionRequest.builder().decision("unknown").build())
                .exchange()
                .expectStatus().isBadRequest();
    }

    private RunMonitoringResponse snapshot(UUID runId, boolean active) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String status = active ? "running" : "completed";
        return RunMonitoringResponse.builder()
                .header(RunMonitoringResponse.HeaderDto.builder()
                        .runId(runId)
                        .title("Мониторинг тестового прогона")
                        .status(status)
                        .statusLabel(active ? "Прогон выполняется" : "Завершено")
                        .tone(active ? "info" : "success")
                        .active(active)
                        .startedAt(now.minusMinutes(5))
                        .updatedAt(now)
                        .refreshIntervalSeconds(2)
                        .build())
                .metadata(List.of())
                .eventLog(List.of())
                .timeline(RunMonitoringResponse.TimelineDto.builder()
                        .steps(List.of())
                        .segments(List.of())
                        .ticks(List.of())
                        .edges(List.of())
                        .overallProgressPercent(active ? 65 : 100)
                        .activeView("timeline")
                        .cursorTime(now)
                        .build())
                .currentTask(RunMonitoringResponse.CurrentTaskDto.builder()
                        .title("Вызов агента")
                        .progressPercent(active ? 65 : 100)
                        .processedItems(665L)
                        .totalItems(1024L)
                        .estimatedRemainingMs(active ? 292000L : null)
                        .visible(true)
                        .build())
                .metricRail(RunMonitoringResponse.MetricRailDto.builder()
                        .tiles(List.of())
                        .blockers(List.of())
                        .build())
                .actions(RunMonitoringResponse.ActionPanelDto.builder()
                        .pause(action("pause", false))
                        .retry(action("retry", false))
                        .approve(action("approve", !active))
                        .reject(action("reject", !active))
                        .scenarioDraft(action("scenarioDraft", !active))
                        .artifacts(action("artifacts", false))
                        .build())
                .artifacts(List.of())
                .pageState(RunMonitoringResponse.PageStateDto.builder()
                        .generatedAt(now)
                        .terminal(!active)
                        .streamRecommended(active)
                        .warnings(List.of())
                        .build())
                .build();
    }

    private RunMonitoringResponse.ActionButtonDto action(String key, boolean enabled) {
        String label = switch (key) {
            case "pause" -> "Пауза";
            case "retry" -> "Повторить";
            case "approve" -> "Утвердить";
            case "reject" -> "Отклонить";
            case "scenarioDraft" -> "Создать сценарий";
            case "artifacts" -> "Открыть артефакты";
            default -> key;
        };
        return RunMonitoringResponse.ActionButtonDto.builder()
                .key(key)
                .label(label)
                .icon(key)
                .visible(true)
                .enabled(enabled)
                .tone("neutral")
                .build();
    }
}
