package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Runs bounded read-only probes and publishes only aggregated measurements. */
@Component
public class DurableQueueSnapshotCollector {

    private final List<DurableQueueSnapshotProbe> probes;
    private final DurableQueueMetrics metrics;
    private final OrchestrationTimeSource timeSource;

    public DurableQueueSnapshotCollector(
            List<DurableQueueSnapshotProbe> probes,
            DurableQueueMetrics metrics,
            OrchestrationTimeSource timeSource
    ) {
        this.probes = probes == null ? List.of() : probes.stream()
                .sorted(Comparator.comparing(probe -> probe.queue().tag()))
                .toList();
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    /** Inspects every registered queue once and fails after all probes have had a chance to run. */
    public Mono<Integer> collectOnce() {
        return Mono.defer(() -> {
            Instant observedAt = timeSource.now();
            return Flux.fromIterable(probes)
                    .concatMap(probe -> runProbe(probe, observedAt))
                    .collectList()
                    .flatMap(runs -> {
                        List<ProbeRun> failures = runs.stream().filter(run -> !run.succeeded()).toList();
                        if (!failures.isEmpty()) {
                            IllegalStateException aggregate = new IllegalStateException(
                                    "Durable queue monitoring failed for " + failures.size() + " queue(s)");
                            failures.forEach(run -> aggregate.addSuppressed(run.failure()));
                            return Mono.error(aggregate);
                        }
                        return Mono.just(runs.size());
                    });
        });
    }

    private Mono<ProbeRun> runProbe(DurableQueueSnapshotProbe probe, Instant observedAt) {
        return Mono.defer(() -> {
            long startedNanos = System.nanoTime();
            return probe.inspect(observedAt)
                    .switchIfEmpty(Mono.error(new IllegalStateException(
                            "Durable queue probe returned no inspection")))
                    .map(inspection -> {
                        if (inspection.snapshot().queue() != probe.queue()) {
                            throw new IllegalStateException(
                                    "Durable queue probe returned a snapshot for another queue");
                        }
                        metrics.publishSnapshot(inspection.snapshot());
                        inspection.reconciliationResults().forEach(result ->
                                metrics.recordReconciliation(probe.queue(), result));
                        metrics.recordOperation(
                                probe.queue(),
                                DurableQueueOperation.RECONCILE,
                                DurableQueueOutcome.SUCCEEDED,
                                elapsed(startedNanos));
                        return ProbeRun.success();
                    })
                    .onErrorResume(error -> {
                        metrics.recordOperation(
                                probe.queue(),
                                DurableQueueOperation.RECONCILE,
                                DurableQueueOutcome.FAILED,
                                elapsed(startedNanos));
                        return Mono.just(ProbeRun.failure(error));
                    });
        });
    }

    private static Duration elapsed(long startedNanos) {
        return Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos));
    }

    private record ProbeRun(boolean succeeded, Throwable failure) {
        private static ProbeRun success() {
            return new ProbeRun(true, null);
        }

        private static ProbeRun failure(Throwable error) {
            return new ProbeRun(false, Objects.requireNonNull(error, "error"));
        }
    }
}
