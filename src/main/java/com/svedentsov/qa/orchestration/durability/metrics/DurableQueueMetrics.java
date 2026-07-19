package com.svedentsov.qa.orchestration.durability.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Queue telemetry whose complete tag vocabulary is fixed by enums. */
@Component
public class DurableQueueMetrics {

    private static final String OPERATIONS = "orchestration_durable_queue_operations_total";
    private static final String OPERATION_DURATION = "orchestration_durable_queue_operation_duration";
    private static final String DEPTH = "orchestration_durable_queue_depth";
    private static final String OLDEST_AGE = "orchestration_durable_queue_oldest_age_seconds";
    private static final String EXPIRED_LEASES = "orchestration_durable_queue_expired_leases";
    private static final String RECONCILIATION = "orchestration_durable_queue_reconciliation_total";
    private static final String ISOLATED = "orchestration_durable_queue_isolated_total";

    private final MeterRegistry registry;
    private final Map<OperationKey, Counter> operationCounters = new ConcurrentHashMap<>();
    private final Map<OperationKey, Timer> operationTimers = new ConcurrentHashMap<>();
    private final Map<ReconciliationKey, Counter> reconciliationCounters = new ConcurrentHashMap<>();
    private final Map<IsolationKey, Counter> isolationCounters = new ConcurrentHashMap<>();
    private final Map<SnapshotKey, AtomicLong> depths = new ConcurrentHashMap<>();
    private final Map<SnapshotKey, AtomicLong> oldestAges = new ConcurrentHashMap<>();
    private final Map<DurableQueueName, AtomicLong> expiredLeases =
            new EnumMap<>(DurableQueueName.class);

    public DurableQueueMetrics(MeterRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        registerSnapshots(this.registry);
    }

    public void recordOperation(
            DurableQueueName queue,
            DurableQueueOperation operation,
            DurableQueueOutcome outcome,
            Duration duration
    ) {
        OperationKey key = new OperationKey(queue, operation, outcome);
        Duration elapsed = Objects.requireNonNull(duration, "duration");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        operationCounters.computeIfAbsent(key, this::operationCounter).increment();
        operationTimers.computeIfAbsent(key, this::operationTimer).record(elapsed);
    }

    public void recordReconciliation(
            DurableQueueName queue,
            DurableQueueReconciliationResult result
    ) {
        ReconciliationKey key = new ReconciliationKey(queue, result);
        reconciliationCounters.computeIfAbsent(key, this::reconciliationCounter).increment();
    }

    public void recordIsolation(
            DurableQueueName queue,
            DurableQueueIsolationReason reason
    ) {
        DurableQueueName requestedQueue = Objects.requireNonNull(queue, "queue");
        DurableQueueIsolationReason normalized = reason == null
                ? DurableQueueIsolationReason.unknown(requestedQueue)
                : reason;
        if (!normalized.supports(requestedQueue)) {
            throw new IllegalArgumentException("isolation reason does not belong to queue");
        }
        IsolationKey key = new IsolationKey(requestedQueue, normalized);
        isolationCounters.computeIfAbsent(key, this::isolationCounter).increment();
    }

    public void publishSnapshot(DurableQueueSnapshot snapshot) {
        DurableQueueSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        for (DurableQueueState state : DurableQueueState.values()) {
            SnapshotKey key = new SnapshotKey(value.queue(), state);
            DurableQueueSnapshot.StateSnapshot stateSnapshot = value.state(state);
            depths.get(key).set(stateSnapshot.depth());
            oldestAges.get(key).set(stateSnapshot.oldestAge().toSeconds());
        }
        expiredLeases.get(value.queue()).set(value.expiredLeases());
    }

    private Counter operationCounter(OperationKey key) {
        return Counter.builder(OPERATIONS)
                .tags(
                        "queue", key.queue().tag(),
                        "operation", key.operation().tag(),
                        "outcome", key.outcome().tag())
                .register(registry);
    }

    private Timer operationTimer(OperationKey key) {
        return Timer.builder(OPERATION_DURATION)
                .publishPercentileHistogram()
                .tags(
                        "queue", key.queue().tag(),
                        "operation", key.operation().tag(),
                        "outcome", key.outcome().tag())
                .register(registry);
    }

    private Counter reconciliationCounter(ReconciliationKey key) {
        return Counter.builder(RECONCILIATION)
                .tags("queue", key.queue().tag(), "result", key.result().tag())
                .register(registry);
    }

    private Counter isolationCounter(IsolationKey key) {
        return Counter.builder(ISOLATED)
                .tags("queue", key.queue().tag(), "reason", key.reason().tag())
                .register(registry);
    }

    private void registerSnapshots(MeterRegistry registry) {
        for (DurableQueueName queue : DurableQueueName.values()) {
            for (DurableQueueState state : DurableQueueState.values()) {
                SnapshotKey key = new SnapshotKey(queue, state);
                AtomicLong depth = new AtomicLong();
                AtomicLong age = new AtomicLong();
                depths.put(key, depth);
                oldestAges.put(key, age);
                Gauge.builder(DEPTH, depth, AtomicLong::get)
                        .tags("queue", queue.tag(), "state", state.tag())
                        .register(registry);
                Gauge.builder(OLDEST_AGE, age, AtomicLong::get)
                        .tags("queue", queue.tag(), "state", state.tag())
                        .register(registry);
            }
            AtomicLong expired = new AtomicLong();
            expiredLeases.put(queue, expired);
            Gauge.builder(EXPIRED_LEASES, expired, AtomicLong::get)
                    .tag("queue", queue.tag())
                    .register(registry);
        }
    }

    private record OperationKey(
            DurableQueueName queue,
            DurableQueueOperation operation,
            DurableQueueOutcome outcome
    ) {
        private OperationKey {
            Objects.requireNonNull(queue, "queue");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    private record ReconciliationKey(
            DurableQueueName queue,
            DurableQueueReconciliationResult result
    ) {
        private ReconciliationKey {
            Objects.requireNonNull(queue, "queue");
            Objects.requireNonNull(result, "result");
        }
    }

    private record IsolationKey(
            DurableQueueName queue,
            DurableQueueIsolationReason reason
    ) {
    }

    private record SnapshotKey(DurableQueueName queue, DurableQueueState state) {
    }
}
