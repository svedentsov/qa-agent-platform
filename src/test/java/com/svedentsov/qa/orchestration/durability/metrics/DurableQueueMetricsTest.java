package com.svedentsov.qa.orchestration.durability.metrics;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DurableQueueMetricsTest {

    @Test
    void metricVocabularyHasAFixedMaximumCardinality() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DurableQueueMetrics metrics = new DurableQueueMetrics(registry);
        assertThat(registry.getMeters()).hasSize(52);

        for (int pass = 0; pass < 2; pass++) {
            for (DurableQueueName queue : DurableQueueName.values()) {
                for (DurableQueueOperation operation : DurableQueueOperation.values()) {
                    for (DurableQueueOutcome outcome : DurableQueueOutcome.values()) {
                        metrics.recordOperation(queue, operation, outcome, Duration.ofMillis(5));
                    }
                }
                for (DurableQueueReconciliationResult result
                        : DurableQueueReconciliationResult.values()) {
                    metrics.recordReconciliation(queue, result);
                }
                metrics.recordIsolation(queue, null);
                metrics.publishSnapshot(new DurableQueueSnapshot(queue, Map.of(), 0));
            }
            for (DurableQueueIsolationReason reason : DurableQueueIsolationReason.values()) {
                metrics.recordIsolation(reason.queue(), reason);
            }
            assertThat(registry.getMeters()).hasSize(460);
        }

        Set<String> allowedTagKeys = Set.of(
                "queue", "operation", "outcome", "state", "result", "reason");
        assertThat(registry.getMeters())
                .flatExtracting(meter -> meter.getId().getTags())
                .allMatch(tag -> allowedTagKeys.contains(tag.getKey()))
                .noneMatch(tag -> Set.of(
                        "eventId", "runId", "sessionId", "taskId", "workerId", "error"
                ).contains(tag.getKey()));
        assertThat(registry.getMeters())
                .extracting(Meter::getId)
                .extracting(Meter.Id::getName)
                .contains(
                        "orchestration_durable_queue_operations_total",
                        "orchestration_durable_queue_operation_duration",
                        "orchestration_durable_queue_depth",
                        "orchestration_durable_queue_oldest_age_seconds",
                        "orchestration_durable_queue_expired_leases",
                        "orchestration_durable_queue_reconciliation_total",
                        "orchestration_durable_queue_isolated_total");
    }

    @Test
    void repeatedSnapshotsUpdateExistingGaugesWithoutCreatingMeters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DurableQueueMetrics metrics = new DurableQueueMetrics(registry);
        int initialMeters = registry.getMeters().size();
        DurableQueueName queue = DurableQueueName.CONVERSATION_PROJECTION;

        metrics.publishSnapshot(new DurableQueueSnapshot(
                queue,
                Map.of(DurableQueueState.READY,
                        new DurableQueueSnapshot.StateSnapshot(7, Duration.ofSeconds(19))),
                2));
        metrics.publishSnapshot(new DurableQueueSnapshot(
                queue,
                Map.of(DurableQueueState.READY,
                        new DurableQueueSnapshot.StateSnapshot(3, Duration.ofSeconds(4))),
                1));

        assertThat(registry.getMeters()).hasSize(initialMeters);
        assertThat(registry.get("orchestration_durable_queue_depth")
                .tags("queue", queue.tag(), "state", "ready")
                .gauge().value()).isEqualTo(3.0);
        assertThat(registry.get("orchestration_durable_queue_oldest_age_seconds")
                .tags("queue", queue.tag(), "state", "ready")
                .gauge().value()).isEqualTo(4.0);
        assertThat(registry.get("orchestration_durable_queue_expired_leases")
                .tag("queue", queue.tag()).gauge().value()).isEqualTo(1.0);
    }

    @Test
    void isolationReasonsCannotLeakAcrossQueuesAndNullUsesBoundedUnknown() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DurableQueueMetrics metrics = new DurableQueueMetrics(registry);

        assertThatThrownBy(() -> metrics.recordIsolation(
                DurableQueueName.TASKBOARD,
                DurableQueueIsolationReason.EXTRACTION_FAILED))
                .isInstanceOf(IllegalArgumentException.class);

        metrics.recordIsolation(DurableQueueName.SOURCE_INGESTION, null);
        assertThat(registry.get("orchestration_durable_queue_isolated_total")
                .tags("queue", "source_ingestion", "reason", "UNKNOWN")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void negativeDurationsAreRejected() {
        DurableQueueMetrics metrics = new DurableQueueMetrics(new SimpleMeterRegistry());
        assertThatThrownBy(() -> metrics.recordOperation(
                DurableQueueName.TASKBOARD,
                DurableQueueOperation.CLAIM,
                DurableQueueOutcome.FAILED,
                Duration.ofNanos(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void concurrentRecordingReusesOneBoundedMeterPair() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DurableQueueMetrics metrics = new DurableQueueMetrics(registry);
        int gauges = registry.getMeters().size();

        IntStream.range(0, 1_000).parallel().forEach(ignored -> metrics.recordOperation(
                DurableQueueName.TASKBOARD,
                DurableQueueOperation.CLAIM,
                DurableQueueOutcome.SUCCEEDED,
                Duration.ofMillis(1)));

        assertThat(registry.getMeters()).hasSize(gauges + 2);
        assertThat(registry.get("orchestration_durable_queue_operations_total")
                .tags("queue", "taskboard", "operation", "claim", "outcome", "succeeded")
                .counter().count()).isEqualTo(1_000.0);
    }
}
