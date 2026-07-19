package com.svedentsov.qa.orchestration.runtime.postrun;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunReviewDiagnosticsServiceTest {

    private PostRunReviewRepository repository;
    private PostRunReviewProperties properties;
    private SimpleMeterRegistry meterRegistry;
    private PostRunReviewDiagnosticsService service;

    @BeforeEach
    void setUp() {
        repository = mock(PostRunReviewRepository.class);
        properties = new PostRunReviewProperties();
        meterRegistry = new SimpleMeterRegistry();
        service = new PostRunReviewDiagnosticsService(
                repository,
                properties,
                new PostRunReviewMetrics(meterRegistry)
        );
        stubCounts(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, Flux.empty());
    }

    @Test
    void reportsStopWhenQueueAndRetryFailureLimitsAreReached() {
        properties.setEnabled(true);
        properties.setMaxQueuedReviews(2);
        properties.setMaxFailedRetryableReviews(2);
        properties.setShadowMode(true);
        properties.setCreateCandidatesInShadow(true);
        properties.setAutoPromote(true);
        properties.setAiReviewerEnabled(true);
        properties.setReviewerVersion("reviewer-v2");
        stubCounts(12L, 2L, 1L, 5L, 1L, 2L, 1L, 1L, 2L, 3L, 4L, 5L,
                Flux.just(reviewRetryAt(Instant.EPOCH)));

        StepVerifier.create(service.snapshot())
                .assertNext(snapshot -> {
                    assertThat(snapshot.operationalState().code()).isEqualTo("STOP");
                    assertThat(snapshot.queue())
                            .extracting(
                                    PostRunReviewDiagnosticsSnapshot.QueueStats::total,
                                    PostRunReviewDiagnosticsSnapshot.QueueStats::queued,
                                    PostRunReviewDiagnosticsSnapshot.QueueStats::failedRetryable,
                                    PostRunReviewDiagnosticsSnapshot.QueueStats::overdueRetryable
                            )
                            .containsExactly(12L, 2L, 2L, 1L);
                    assertThat(snapshot.outcomes())
                            .extracting(
                                    PostRunReviewDiagnosticsSnapshot.OutcomeStats::noOp,
                                    PostRunReviewDiagnosticsSnapshot.OutcomeStats::candidatesCreated,
                                    PostRunReviewDiagnosticsSnapshot.OutcomeStats::blockedBySafety,
                                    PostRunReviewDiagnosticsSnapshot.OutcomeStats::skippedByPolicy,
                                    PostRunReviewDiagnosticsSnapshot.OutcomeStats::failed
                            )
                            .containsExactly(1L, 2L, 3L, 4L, 5L);
                    assertThat(codes(snapshot)).containsExactlyInAnyOrder(
                            "queue_backpressure",
                            "failure_circuit_open",
                            "retry_overdue",
                            "safety_blocked"
                    );
                    assertThat(snapshot.runtimePolicy())
                            .extracting(
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::enabled,
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::shadowMode,
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::createCandidatesInShadow,
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::autoPromote,
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::aiReviewerEnabled,
                                    PostRunReviewDiagnosticsSnapshot.RuntimePolicy::reviewerVersion
                            )
                            .containsExactly(true, true, true, true, true, "reviewer-v2");
                    assertThat(snapshot.qualityGates().shadowMode()).contains("Shadow mode");
                    assertThat(snapshot.qualityGates().autoApply()).contains("autoPromote");
                    assertThat(snapshot.traceEvents()).contains("post_run_review_replay_requested");
                    assertThat(snapshot.auditEvents()).contains("REPLAY_DRY_RUN");
                    assertThat(snapshot.metricNames()).contains("agent_post_run_review_total_size");
                })
                .verifyComplete();

        assertThat(meterRegistry.get("agent_post_run_review_queue_size").gauge().value()).isEqualTo(2.0d);
        assertThat(meterRegistry.get("agent_post_run_review_total_size").gauge().value()).isEqualTo(12.0d);
    }

    @Test
    void reportsWarningsBeforeTheStopLimitsAndForSafetySignals() {
        properties.setEnabled(true);
        properties.setMaxQueuedReviews(6);
        properties.setMaxFailedRetryableReviews(4);
        stubCounts(10L, 4L, 1L, 2L, 1L, 1L, 1L, 0L, 0L, 1L, 0L, 0L,
                Flux.just(reviewRetryAt(Instant.EPOCH)));

        StepVerifier.create(service.snapshot())
                .assertNext(snapshot -> {
                    assertThat(snapshot.operationalState().code()).isEqualTo("WARNING");
                    assertThat(codes(snapshot)).containsExactlyInAnyOrder(
                            "queue_pressure",
                            "review_failures_present",
                            "retry_overdue",
                            "safety_blocked"
                    );
                    assertThat(snapshot.diagnostics())
                            .extracting(PostRunReviewDiagnosticsSnapshot.DiagnosticItem::severity)
                            .containsOnly("warning");
                })
                .verifyComplete();
    }

    @Test
    void reportsDisabledStateWithoutHidingThatTheFeatureIsOff() {
        properties.setEnabled(false);

        StepVerifier.create(service.snapshot())
                .assertNext(snapshot -> {
                    assertThat(snapshot.operationalState().code()).isEqualTo("DISABLED");
                    assertThat(snapshot.runtimePolicy().enabled()).isFalse();
                    assertThat(codes(snapshot)).containsExactly("feature_disabled");
                })
                .verifyComplete();
    }

    @Test
    void treatsMissingCountersAsZeroAndReportsNoFindingsForAHealthyQueue() {
        when(repository.count()).thenReturn(Mono.empty());
        for (PostRunReviewStatus status : PostRunReviewStatus.values()) {
            when(repository.countByStatus(status.name())).thenReturn(Mono.empty());
        }
        for (PostRunReviewOutcome outcome : PostRunReviewOutcome.values()) {
            when(repository.countByOutcome(outcome.name())).thenReturn(Mono.empty());
        }
        when(repository.findByStatusOrderByCreatedAtDesc(PostRunReviewStatus.FAILED_RETRYABLE.name()))
                .thenReturn(Flux.empty());
        properties.setEnabled(true);

        StepVerifier.create(service.snapshot())
                .assertNext(snapshot -> {
                    assertThat(snapshot.operationalState().code()).isEqualTo("OK");
                    assertThat(snapshot.queue().total()).isZero();
                    assertThat(snapshot.queue().overdueRetryable()).isZero();
                    assertThat(snapshot.outcomes().failed()).isZero();
                    assertThat(codes(snapshot)).containsExactly("no_findings");
                    assertThat(snapshot.runtimePolicy().asyncEnabled()).isTrue();
                    assertThat(snapshot.qualityGates().shadowMode()).contains("выключен");
                    assertThat(snapshot.qualityGates().autoApply()).contains("выключен");
                })
                .verifyComplete();
    }

    private void stubCounts(
            long total,
            long queued,
            long running,
            long completed,
            long skipped,
            long failedRetryable,
            long failedFinal,
            long noOp,
            long candidatesCreated,
            long blockedBySafety,
            long skippedByPolicy,
            long failed,
            Flux<PostRunReviewRecord> retryableReviews
    ) {
        when(repository.count()).thenReturn(Mono.just(total));
        when(repository.countByStatus(PostRunReviewStatus.QUEUED.name())).thenReturn(Mono.just(queued));
        when(repository.countByStatus(PostRunReviewStatus.RUNNING.name())).thenReturn(Mono.just(running));
        when(repository.countByStatus(PostRunReviewStatus.COMPLETED.name())).thenReturn(Mono.just(completed));
        when(repository.countByStatus(PostRunReviewStatus.SKIPPED.name())).thenReturn(Mono.just(skipped));
        when(repository.countByStatus(PostRunReviewStatus.FAILED_RETRYABLE.name())).thenReturn(Mono.just(failedRetryable));
        when(repository.countByStatus(PostRunReviewStatus.FAILED_FINAL.name())).thenReturn(Mono.just(failedFinal));
        when(repository.countByOutcome(PostRunReviewOutcome.NO_OP.name())).thenReturn(Mono.just(noOp));
        when(repository.countByOutcome(PostRunReviewOutcome.CANDIDATES_CREATED.name())).thenReturn(Mono.just(candidatesCreated));
        when(repository.countByOutcome(PostRunReviewOutcome.BLOCKED_BY_SAFETY.name())).thenReturn(Mono.just(blockedBySafety));
        when(repository.countByOutcome(PostRunReviewOutcome.SKIPPED_BY_POLICY.name())).thenReturn(Mono.just(skippedByPolicy));
        when(repository.countByOutcome(PostRunReviewOutcome.FAILED.name())).thenReturn(Mono.just(failed));
        when(repository.findByStatusOrderByCreatedAtDesc(PostRunReviewStatus.FAILED_RETRYABLE.name()))
                .thenReturn(retryableReviews);
    }

    private PostRunReviewRecord reviewRetryAt(Instant retryAt) {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setNextRetryAt(retryAt);
        return record;
    }

    private List<String> codes(PostRunReviewDiagnosticsSnapshot snapshot) {
        return snapshot.diagnostics().stream()
                .map(PostRunReviewDiagnosticsSnapshot.DiagnosticItem::code)
                .toList();
    }
}
