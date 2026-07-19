package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueState;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DurableQueueSnapshotCollectorTest {

    @Test
    void allProbesRunAndFailureIsReportedAfterSuccessfulSnapshotsArePublished() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DurableQueueMetrics metrics = new DurableQueueMetrics(registry);
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        DurableQueueSnapshotProbe successful = probe(
                DurableQueueName.CONVERSATION_PROJECTION,
                Mono.just(new DurableQueueInspection(
                        new DurableQueueSnapshot(
                                DurableQueueName.CONVERSATION_PROJECTION,
                                Map.of(DurableQueueState.READY,
                                        new DurableQueueSnapshot.StateSnapshot(
                                                2, Duration.ofSeconds(7))),
                                1),
                        Set.of(DurableQueueReconciliationResult.EXPIRED_LEASE))));
        DurableQueueSnapshotProbe failed = probe(
                DurableQueueName.SOURCE_INGESTION,
                Mono.error(new IllegalStateException("database unavailable")));
        DurableQueueSnapshotCollector collector = new DurableQueueSnapshotCollector(
                List.of(failed, successful), metrics, () -> observedAt);

        StepVerifier.create(collector.collectOnce())
                .expectErrorSatisfies(error -> {
                    assertThat(error).hasMessageContaining("1 queue");
                    assertThat(error.getSuppressed()).hasSize(1);
                })
                .verify();

        assertThat(registry.get("orchestration_durable_queue_depth")
                .tags("queue", "conversation_projection", "state", "ready")
                .gauge().value()).isEqualTo(2.0);
        assertThat(registry.get("orchestration_durable_queue_reconciliation_total")
                .tags("queue", "conversation_projection", "result", "expired_lease")
                .counter().count()).isEqualTo(1.0);
        assertThat(registry.get("orchestration_durable_queue_operations_total")
                .tags("queue", "conversation_projection", "operation", "reconcile", "outcome", "succeeded")
                .counter().count()).isEqualTo(1.0);
        assertThat(registry.get("orchestration_durable_queue_operations_total")
                .tags("queue", "source_ingestion", "operation", "reconcile", "outcome", "failed")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void probeCannotPublishAnotherQueuesSnapshot() {
        DurableQueueSnapshotProbe invalid = probe(
                DurableQueueName.TASKBOARD,
                Mono.just(new DurableQueueInspection(
                        new DurableQueueSnapshot(
                                DurableQueueName.TRANSCRIPT_RECOVERY, Map.of(), 0),
                        Set.of())));
        DurableQueueSnapshotCollector collector = new DurableQueueSnapshotCollector(
                List.of(invalid),
                new DurableQueueMetrics(new SimpleMeterRegistry()),
                () -> Instant.EPOCH);

        StepVerifier.create(collector.collectOnce())
                .expectErrorMatches(error -> error.getMessage().contains("1 queue"))
                .verify();
    }

    private DurableQueueSnapshotProbe probe(
            DurableQueueName queue,
            Mono<DurableQueueInspection> result
    ) {
        return new DurableQueueSnapshotProbe() {
            @Override
            public DurableQueueName queue() {
                return queue;
            }

            @Override
            public Mono<DurableQueueInspection> inspect(Instant observedAt) {
                return result;
            }
        };
    }
}
