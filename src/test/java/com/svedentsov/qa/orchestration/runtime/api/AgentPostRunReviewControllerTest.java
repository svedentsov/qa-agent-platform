package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewAuditEvent;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewAuditRepository;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewDiagnosticsSnapshot;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewOutcome;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewQuery;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewRecord;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewReplayCommand;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewRunner;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentPostRunReviewControllerTest {

    @Mock
    private PostRunReviewService reviewService;

    @Mock
    private PostRunReviewRunner runner;

    @Mock
    private PostRunReviewDiagnosticsService diagnosticsService;

    @Mock
    private PostRunReviewAuditRepository auditRepository;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient
                .bindToController(new AgentPostRunReviewController(reviewService, runner, diagnosticsService, auditRepository))
                .build();
    }

    @Test
    void listReturnsReviewDtosAndPassesFiltersToService() {
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord record = record(reviewId, trajectoryId);
        record.setCandidateRefsJson("""
                [{
                  "refType": "agent_learning_candidate",
                  "refId": "candidate-1",
                  "decisionType": "TEST_GAP",
                  "status": "CREATED"
                }]
                """);
        when(reviewService.list(any(PostRunReviewQuery.class))).thenReturn(Flux.just(record));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/post-run-reviews")
                        .queryParam("status", "COMPLETED")
                        .queryParam("outcome", "CANDIDATES_CREATED")
                        .queryParam("source", "agent_task_board")
                        .queryParam("runtimeModeId", "AGENT_DEFAULT")
                        .queryParam("limit", "25")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(reviewId.toString())
                .jsonPath("$[0].trajectoryId").isEqualTo(trajectoryId.toString())
                .jsonPath("$[0].status").isEqualTo("COMPLETED")
                .jsonPath("$[0].outcome").isEqualTo("CANDIDATES_CREATED")
                .jsonPath("$[0].source").isEqualTo("agent_task_board")
                .jsonPath("$[0].runtimeModeId").isEqualTo("AGENT_DEFAULT")
                .jsonPath("$[0].candidateRefs[0].refId").isEqualTo("candidate-1")
                .jsonPath("$[0].candidateRefs[0].decisionType").isEqualTo("TEST_GAP")
                .jsonPath("$[0].display.statusLabel").isEqualTo("Завершено")
                .jsonPath("$[0].display.outcomeLabel").isEqualTo("Созданы кандидаты")
                .jsonPath("$[0].diagnostics.hasCandidates").isEqualTo(true)
                .jsonPath("$[0].retryable").isEqualTo(false);

        ArgumentCaptor<PostRunReviewQuery> queryCaptor = ArgumentCaptor.forClass(PostRunReviewQuery.class);
        verify(reviewService).list(queryCaptor.capture());
        PostRunReviewQuery query = queryCaptor.getValue();
        assertThat(query.status()).isEqualTo("COMPLETED");
        assertThat(query.outcome()).isEqualTo("CANDIDATES_CREATED");
        assertThat(query.source()).isEqualTo("agent_task_board");
        assertThat(query.runtimeModeId()).isEqualTo("AGENT_DEFAULT");
        assertThat(query.limit()).isEqualTo(25);
    }

    @Test
    void getReturnsDetailDto() {
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        when(reviewService.get(reviewId)).thenReturn(Mono.just(record(reviewId, trajectoryId)));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/{reviewId}", reviewId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(reviewId.toString())
                .jsonPath("$.trajectoryId").isEqualTo(trajectoryId.toString())
                .jsonPath("$.evidenceSummary").isEqualTo("Evidence summary")
                .jsonPath("$.display.sourceLabel").isEqualTo("Доска задач агента")
                .jsonPath("$.diagnostics.state").isEqualTo("completed")
                .jsonPath("$.retryable").isEqualTo(false);

        verify(reviewService).get(reviewId);
    }

    @Test
    void diagnosticsReturnsOperationalSnapshot() {
        when(diagnosticsService.snapshot()).thenReturn(Mono.just(diagnosticsSnapshot()));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/diagnostics")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.operationalState.code").isEqualTo("OK")
                .jsonPath("$.queue.queued").isEqualTo(1)
                .jsonPath("$.outcomes.candidatesCreated").isEqualTo(2)
                .jsonPath("$.qualityGates.autoApply").isEqualTo("Auto-apply выключен по умолчанию.")
                .jsonPath("$.metricNames[0]").isEqualTo("agent_post_run_review_events_total");
    }

    @Test
    void auditEventsReturnRussianLabelsAndRedactedDetails() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewAuditEvent event = new PostRunReviewAuditEvent();
        event.setId(UUID.randomUUID());
        event.setReviewId(reviewId);
        event.setEventType("REPLAY_QUEUED");
        event.setActor("qa-admin");
        event.setReason("manual verification");
        event.setDetailsJson("{\"traceEvent\":\"post_run_review_replay_requested\"}");
        event.setCreatedAt(Instant.parse("2026-07-04T01:10:00Z"));
        when(auditRepository.findByReviewIdOrderByCreatedAtDesc(reviewId)).thenReturn(Flux.just(event));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/{reviewId}/audit-events", reviewId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].eventType").isEqualTo("REPLAY_QUEUED")
                .jsonPath("$[0].eventLabel").isEqualTo("Replay поставлен в очередь")
                .jsonPath("$[0].details.traceEvent").isEqualTo("post_run_review_replay_requested");
    }

    @Test
    void retryQueuesAndRunsRetryableReview() {
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord queued = record(reviewId, trajectoryId);
        queued.setStatus(PostRunReviewStatus.QUEUED.name());
        queued.setOutcome(null);
        queued.setRetryCount(1);
        PostRunReviewRecord completed = record(reviewId, trajectoryId);
        completed.setRetryCount(1);
        when(reviewService.retry(reviewId)).thenReturn(Mono.just(queued));
        when(runner.run(any(PostRunReviewRecord.class))).thenReturn(Mono.just(completed));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/{reviewId}/retry", reviewId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(reviewId.toString())
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.retryCount").isEqualTo(1);

        verify(reviewService).retry(reviewId);
        verify(runner).run(queued);
    }

    @Test
    void replayRejectsRequestWithoutApprovalGuard() {
        UUID reviewId = UUID.randomUUID();
        when(reviewService.replay(any(PostRunReviewReplayCommand.class)))
                .thenReturn(Mono.error(new IllegalStateException("post_run_review_replay_requires_admin_approval")));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/replay")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "reviewId": "%s",
                          "force": false,
                          "approved": false,
                          "dryRun": false,
                          "approvalScope": "POST_RUN_REVIEW_REPLAY",
                          "actor": "qa-admin",
                          "reason": "manual verification"
                        }
                        """.formatted(reviewId))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void replayWithApprovalQueuesAndRunsReview() {
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord queued = record(reviewId, trajectoryId);
        queued.setStatus(PostRunReviewStatus.QUEUED.name());
        queued.setSource("manual_replay");
        PostRunReviewRecord completed = record(reviewId, trajectoryId);
        completed.setSource("manual_replay");
        when(reviewService.replay(any(PostRunReviewReplayCommand.class))).thenReturn(Mono.just(queued));
        when(runner.run(queued)).thenReturn(Mono.just(completed));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/replay")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "reviewId": "%s",
                          "force": true,
                          "approved": true,
                          "dryRun": false,
                          "approvalScope": "POST_RUN_REVIEW_REPLAY",
                          "actor": "qa-admin",
                          "reason": "manual verification"
                        }
                        """.formatted(reviewId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(reviewId.toString())
                .jsonPath("$.display.sourceLabel").isEqualTo("Ручной replay");

        verify(reviewService).replay(any(PostRunReviewReplayCommand.class));
        verify(runner).run(queued);
    }

    @Test
    void replayDryRunDoesNotRunReviewer() {
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord existing = record(reviewId, trajectoryId);
        when(reviewService.replay(any(PostRunReviewReplayCommand.class))).thenReturn(Mono.just(existing));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/post-run-reviews/replay")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "reviewId": "%s",
                          "force": true,
                          "approved": true,
                          "dryRun": true,
                          "approvalScope": "ADMIN",
                          "actor": "qa-admin",
                          "reason": "check replay guard"
                        }
                        """.formatted(reviewId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(reviewId.toString())
                .jsonPath("$.status").isEqualTo("COMPLETED");
    }

    private PostRunReviewRecord record(UUID reviewId, UUID trajectoryId) {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(reviewId);
        record.setTrajectoryId(trajectoryId);
        record.setSourceTaskId(UUID.randomUUID());
        record.setTenantId("tenant-1");
        record.setProjectId("project-1");
        record.setWorkspaceId("workspace-1");
        record.setSessionId("session-1");
        record.setRuntimeModeId("AGENT_DEFAULT");
        record.setRuntimeModeFingerprint("mode_test123456");
        record.setReviewerVersion("post-run-reviewer-v1");
        record.setSource("agent_task_board");
        record.setStatus(PostRunReviewStatus.COMPLETED.name());
        record.setOutcome(PostRunReviewOutcome.CANDIDATES_CREATED.name());
        record.setEvidenceSummary("Evidence summary");
        record.setCandidateRefsJson("[]");
        record.setRetryCount(0);
        record.setCreatedAt(Instant.parse("2026-07-04T01:00:00Z"));
        record.setStartedAt(Instant.parse("2026-07-04T01:00:01Z"));
        record.setCompletedAt(Instant.parse("2026-07-04T01:00:02Z"));
        record.setUpdatedAt(Instant.parse("2026-07-04T01:00:02Z"));
        return record;
    }

    private PostRunReviewDiagnosticsSnapshot diagnosticsSnapshot() {
        return new PostRunReviewDiagnosticsSnapshot(
                Instant.parse("2026-07-04T01:20:00Z"),
                new PostRunReviewDiagnosticsSnapshot.OperationalState(
                        "OK",
                        "Работает штатно",
                        "Очередь под контролем, автоматическое применение отключено."
                ),
                new PostRunReviewDiagnosticsSnapshot.QueueStats(5, 1, 0, 3, 0, 1, 0, 0, 500, 100),
                new PostRunReviewDiagnosticsSnapshot.OutcomeStats(1, 2, 0, 0, 1),
                new PostRunReviewDiagnosticsSnapshot.RuntimePolicy(false, true, false, false, false, false, 3, "v-test"),
                new PostRunReviewDiagnosticsSnapshot.QualityGates(
                        "Кандидаты не применяются напрямую и проходят Learning Gate.",
                        "Memory candidate остается draft до отдельной активации.",
                        "Skill proposal требует approval, dry-run, canary и rollback-контур.",
                        "Policy recommendation требует отдельного admin approval.",
                        "Повторный review переиспользует существующий candidate по trajectory/type/targetRef.",
                        "Shadow mode выключен.",
                        "Auto-apply выключен по умолчанию."
                ),
                List.of(new PostRunReviewDiagnosticsSnapshot.DiagnosticItem(
                        "no_findings",
                        "Критичных сигналов нет",
                        "info",
                        "Диагностика не видит backpressure."
                )),
                List.of("post_run_review_queued"),
                List.of("QUEUED"),
                List.of("agent_post_run_review_events_total")
        );
    }
}
