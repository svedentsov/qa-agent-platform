package com.svedentsov.qa.orchestration.runtime.postrun;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunReviewMetricsTest {

    @Test
    void recordsEveryEventWithBoundedKnownUnknownAndCustomTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PostRunReviewMetrics metrics = new PostRunReviewMetrics(registry);
        PostRunReviewRecord record = record();

        metrics.recordQueued(record);
        record.setStatus(PostRunReviewStatus.RUNNING.name());
        metrics.recordRunning(record);
        record.setStatus(PostRunReviewStatus.COMPLETED.name());
        record.setOutcome(PostRunReviewOutcome.CANDIDATES_CREATED.name());
        metrics.recordCompleted(record);
        record.setStatus(PostRunReviewStatus.SKIPPED.name());
        record.setOutcome("unexpected");
        metrics.recordSkipped(record);
        record.setStatus(PostRunReviewStatus.FAILED_FINAL.name());
        record.setFailureType(PostRunReviewFailureTypes.REVIEWER_TIMEOUT);
        metrics.recordFailed(record);
        record.setFailureType("custom_failure");
        metrics.recordFailed(record);
        record.setFailureType(null);
        metrics.recordFailed(record);

        metrics.recordRetry(record, null);
        metrics.recordRetry(record, "queued");
        metrics.recordRetry(record, "unbounded");
        metrics.recordReplay(record, "dry_run", null);
        metrics.recordReplay(record, "completed", " ");
        metrics.recordReplay(record, "failed", "ADMIN");

        assertThat(registry.getMeters()).isNotEmpty();
        assertThat(registry.find("agent_post_run_review_events_total").counters()).isNotEmpty();
        assertThat(registry.find("agent_post_run_review_retry_total").counters()).hasSize(2);
        assertThat(registry.find("agent_post_run_review_replay_total").counters()).hasSize(3);
    }

    @Test
    void noopMetricsAcceptNullAndMalformedRecordsWithoutThrowing() {
        PostRunReviewMetrics metrics = new PostRunReviewMetrics();
        metrics.recordQueued(null);
        metrics.recordRunning(null);
        metrics.recordCompleted(null);
        metrics.recordSkipped(null);
        metrics.recordFailed(null);
        metrics.recordRetry(null, " ");
        metrics.recordReplay(null, null, null);

        PostRunReviewRecord unknown = new PostRunReviewRecord();
        unknown.setStatus(" custom-status ");
        unknown.setSource(" custom-source ");
        unknown.setRuntimeModeId(" custom-mode ");
        unknown.setOutcome(null);
        unknown.setFailureType(" ");
        metrics.recordCompleted(unknown);
        metrics.recordFailed(unknown);
        unknown.setRuntimeModeId("TMS_WORKER");
        metrics.recordQueued(unknown);
    }

    @Test
    void updatesAllQueueGaugesAndIgnoresMissingSnapshot() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PostRunReviewMetrics metrics = new PostRunReviewMetrics(registry);
        metrics.updateGauges(null);
        metrics.updateGauges(new PostRunReviewDiagnosticsSnapshot(
                Instant.now(), null, null, null, null, null,
                List.of(), List.of(), List.of(), List.of()));
        PostRunReviewDiagnosticsSnapshot.QueueStats queue =
                new PostRunReviewDiagnosticsSnapshot.QueueStats(10, 2, 3, 1, 1, 4, 0, 0, 100, 100);
        metrics.updateGauges(new PostRunReviewDiagnosticsSnapshot(
                Instant.now(), null, queue, null, null, null,
                List.of(), List.of(), List.of(), List.of()));

        assertThat(registry.get("agent_post_run_review_queue_size").gauge().value()).isEqualTo(2.0);
        assertThat(registry.get("agent_post_run_review_running_size").gauge().value()).isEqualTo(3.0);
        assertThat(registry.get("agent_post_run_review_failed_retryable_size").gauge().value()).isEqualTo(4.0);
        assertThat(registry.get("agent_post_run_review_total_size").gauge().value()).isEqualTo(10.0);
    }

    @Test
    void durationUsesCompletedOrUpdatedTimeAndNeverReturnsNegativeValues() {
        assertThat(PostRunReviewMetrics.durationMs(null)).isZero();
        PostRunReviewRecord record = new PostRunReviewRecord();
        assertThat(PostRunReviewMetrics.durationMs(record)).isZero();
        record.setCreatedAt(Instant.parse("2026-07-01T00:00:00Z"));
        assertThat(PostRunReviewMetrics.durationMs(record)).isZero();
        record.setUpdatedAt(Instant.parse("2026-07-01T00:00:01Z"));
        assertThat(PostRunReviewMetrics.durationMs(record)).isEqualTo(1000L);
        record.setCompletedAt(Instant.parse("2026-07-01T00:00:02Z"));
        assertThat(PostRunReviewMetrics.durationMs(record)).isEqualTo(2000L);
        record.setCompletedAt(Instant.parse("2025-07-01T00:00:00Z"));
        assertThat(PostRunReviewMetrics.durationMs(record)).isZero();
    }

    private PostRunReviewRecord record() {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setStatus(PostRunReviewStatus.QUEUED.name());
        record.setSource("runtime");
        record.setRuntimeModeId("TMS_WORKER");
        record.setCreatedAt(Instant.parse("2026-07-01T00:00:00Z"));
        record.setCompletedAt(Instant.parse("2026-07-01T00:00:01Z"));
        return record;
    }
}
