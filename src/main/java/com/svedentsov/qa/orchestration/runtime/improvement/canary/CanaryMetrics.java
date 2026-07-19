package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Низкокардинальные показатели управляемого пробного запуска и отката. */
@Component
final class CanaryMetrics {

    private static final List<String> OUTCOMES = List.of("succeeded", "failed", "cancelled");

    enum Operation {
        START("start"),
        ADMIT("admit"),
        EXECUTE("execute"),
        MONITOR("monitor"),
        ROLLBACK("rollback"),
        EMERGENCY_STOP("emergency_stop");

        private final String tag;

        Operation(String tag) {
            this.tag = tag;
        }
    }

    private final MeterRegistry registry;
    private final Map<MetricKey, Counter> operationCounters;
    private final Map<MetricKey, Timer> operationTimers;

    @Autowired
    CanaryMetrics(MeterRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        Map<MetricKey, Counter> counters = new LinkedHashMap<>();
        Map<MetricKey, Timer> timers = new LinkedHashMap<>();
        for (Operation operation : Operation.values()) {
            for (String outcome : OUTCOMES) {
                MetricKey key = new MetricKey(operation, outcome);
                counters.put(key, registry.counter(
                        "orchestration.canary.operations",
                        "operation", operation.tag,
                        "outcome", outcome));
                timers.put(key, Timer.builder("orchestration.canary.operation.duration")
                        .tags("operation", operation.tag, "outcome", outcome)
                        .register(registry));
            }
        }
        this.operationCounters = Map.copyOf(counters);
        this.operationTimers = Map.copyOf(timers);
    }

    private CanaryMetrics() {
        this.registry = null;
        this.operationCounters = Map.of();
        this.operationTimers = Map.of();
    }

    static CanaryMetrics noop() {
        return new CanaryMetrics();
    }

    <T> Mono<T> observe(Operation operation, Mono<T> source) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(source, "source");
        if (registry == null) {
            return source;
        }
        return Mono.defer(() -> {
            long startedAt = System.nanoTime();
            AtomicBoolean terminated = new AtomicBoolean();
            return source
                    .doOnSuccess(value -> recordOnce(
                            terminated, operation, value == null ? "failed" : "succeeded", startedAt))
                    .doOnError(error -> recordOnce(terminated, operation, "failed", startedAt))
                    .doOnCancel(() -> recordOnce(terminated, operation, "cancelled", startedAt));
        });
    }

    private void recordOnce(
            AtomicBoolean terminated,
            Operation operation,
            String outcome,
            long startedAt
    ) {
        if (!terminated.compareAndSet(false, true)) {
            return;
        }
        MetricKey key = new MetricKey(operation, outcome);
        operationCounters.get(key).increment();
        operationTimers.get(key).record(
                System.nanoTime() - startedAt,
                java.util.concurrent.TimeUnit.NANOSECONDS);
    }

    private record MetricKey(Operation operation, String outcome) {
    }
}
