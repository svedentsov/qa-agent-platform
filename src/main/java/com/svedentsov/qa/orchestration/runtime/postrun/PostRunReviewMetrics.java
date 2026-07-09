package com.svedentsov.qa.orchestration.runtime.postrun;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Описывает вложенный компонент Post Run Review Metrics, используемый в контуре post-run анализа agent runtime.
 */
@Component
public class PostRunReviewMetrics {

    private static final PostRunReviewMetrics NOOP = new PostRunReviewMetrics(null);
    private static final String UNKNOWN = "unknown";
    private final MeterRegistry meterRegistry;
    private final AtomicLong queuedGauge = new AtomicLong();
    private final AtomicLong runningGauge = new AtomicLong();
    private final AtomicLong failedRetryableGauge = new AtomicLong();
    private final AtomicLong totalGauge = new AtomicLong();

    public static PostRunReviewMetrics noop() {
        return NOOP;
    }

    PostRunReviewMetrics() {
        this(null);
    }

    @Autowired
    public PostRunReviewMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        if (meterRegistry != null) {
            Gauge.builder("agent_post_run_review_queue_size", queuedGauge, AtomicLong::get).register(meterRegistry);
            Gauge.builder("agent_post_run_review_running_size", runningGauge, AtomicLong::get).register(meterRegistry);
            Gauge.builder("agent_post_run_review_failed_retryable_size", failedRetryableGauge, AtomicLong::get).register(meterRegistry);
            Gauge.builder("agent_post_run_review_total_size", totalGauge, AtomicLong::get).register(meterRegistry);
        }
    }

    public void recordQueued(PostRunReviewRecord record) {
        counter("agent_post_run_review_events_total", tags(record, "queued", "none")).increment();
    }

    public void recordRunning(PostRunReviewRecord record) {
        counter("agent_post_run_review_events_total", tags(record, "running", "none")).increment();
    }

    public void recordCompleted(PostRunReviewRecord record) {
        counter("agent_post_run_review_events_total", tags(record, "completed", outcome(record))).increment();
        recordDuration(record, "completed");
    }

    public void recordSkipped(PostRunReviewRecord record) {
        counter("agent_post_run_review_events_total", tags(record, "skipped", outcome(record))).increment();
        recordDuration(record, "skipped");
    }

    public void recordFailed(PostRunReviewRecord record) {
        counter("agent_post_run_review_events_total", tags(record, "failed", failure(record))).increment();
        recordDuration(record, "failed");
    }

    public void recordRetry(PostRunReviewRecord record, String result) {
        counter("agent_post_run_review_retry_total", tags(record, safeTag(result), status(record))).increment();
    }

    public void recordReplay(PostRunReviewRecord record, String result, String approvalScope) {
        counter(
                "agent_post_run_review_replay_total",
                tags(record, safeTag(result), safeTag(approvalScope))
        ).increment();
    }

    public void updateGauges(PostRunReviewDiagnosticsSnapshot snapshot) {
        if (snapshot == null || snapshot.queue() == null) {
            return;
        }
        queuedGauge.set(snapshot.queue().queued());
        runningGauge.set(snapshot.queue().running());
        failedRetryableGauge.set(snapshot.queue().failedRetryable());
        totalGauge.set(snapshot.queue().total());
    }

    private void recordDuration(PostRunReviewRecord record, String result) {
        if (record == null || record.getCreatedAt() == null || record.getCompletedAt() == null) {
            return;
        }
        long millis = Math.max(0L, Duration.between(record.getCreatedAt(), record.getCompletedAt()).toMillis());
        timer("agent_post_run_review_duration", tags(record, result, status(record))).record(Duration.ofMillis(millis));
    }

    private Counter counter(String name, Tags tags) {
        if (meterRegistry == null) {
            return Counter.builder(name).tags(tags).register(new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        }
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private Timer timer(String name, Tags tags) {
        if (meterRegistry == null) {
            return Timer.builder(name).tags(tags).register(new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        }
        return Timer.builder(name).tags(tags).register(meterRegistry);
    }

    private Tags tags(PostRunReviewRecord record, String event, String result) {
        return Tags.of(
                "event", safeTag(event),
                "result", safeTag(result),
                "status", status(record),
                "source", safeTag(record == null ? null : record.getSource()),
                "runtimeMode", safeTag(record == null ? null : record.getRuntimeModeId())
        );
    }

    private String status(PostRunReviewRecord record) {
        return safeTag(record == null ? null : record.getStatus());
    }

    private String outcome(PostRunReviewRecord record) {
        return safeTag(record == null ? null : record.getOutcome());
    }

    private String failure(PostRunReviewRecord record) {
        return safeTag(record == null ? null : record.getFailureType());
    }

    private String safeTag(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_:-]+", "_");
        return normalized.length() > 80 ? normalized.substring(0, 80) : normalized;
    }

    public static long durationMs(PostRunReviewRecord record) {
        if (record == null || record.getCreatedAt() == null) {
            return 0L;
        }
        Instant end = record.getCompletedAt() == null ? record.getUpdatedAt() : record.getCompletedAt();
        if (end == null) {
            return 0L;
        }
        return Math.max(0L, Duration.between(record.getCreatedAt(), end).toMillis());
    }
}
