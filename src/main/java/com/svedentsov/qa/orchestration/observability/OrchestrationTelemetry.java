package com.svedentsov.qa.orchestration.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Lifecycle observations with fixed low-cardinality dimensions and Reactor context propagation. */
@Component
public class OrchestrationTelemetry {

    private final ObservationRegistry observationRegistry;
    private final MeterRegistry meterRegistry;

    public OrchestrationTelemetry(ObservationRegistry observationRegistry, MeterRegistry meterRegistry) {
        this.observationRegistry = observationRegistry;
        this.meterRegistry = meterRegistry;
    }

    public static OrchestrationTelemetry noop() {
        return new OrchestrationTelemetry(null, null);
    }

    public <T> Mono<T> observeMono(Operation operation, String correlationId, Mono<T> work) {
        if (observationRegistry == null || meterRegistry == null) {
            return work == null ? Mono.empty() : work;
        }
        return Mono.deferContextual(contextView -> {
            Observation parent = contextView.getOrDefault(ObservationThreadLocalAccessor.KEY, null);
            Lifecycle lifecycle = start(operation, correlationId, parent);
            return (work == null ? Mono.<T>empty() : work)
                    .doOnError(lifecycle::error)
                    .contextWrite(context -> context.put(ObservationThreadLocalAccessor.KEY, lifecycle.observation))
                    .doFinally(lifecycle::finish);
        });
    }

    public <T> Flux<T> observeFlux(Operation operation, String correlationId, Flux<T> work) {
        if (observationRegistry == null || meterRegistry == null) {
            return work == null ? Flux.empty() : work;
        }
        return Flux.deferContextual(contextView -> {
            Observation parent = contextView.getOrDefault(ObservationThreadLocalAccessor.KEY, null);
            Lifecycle lifecycle = start(operation, correlationId, parent);
            return (work == null ? Flux.<T>empty() : work)
                    .doOnError(lifecycle::error)
                    .contextWrite(context -> context.put(ObservationThreadLocalAccessor.KEY, lifecycle.observation))
                    .doFinally(lifecycle::finish);
        });
    }

    public <T> T observeSupplier(Operation operation, String correlationId, Supplier<T> work) {
        if (observationRegistry == null || meterRegistry == null) {
            return work.get();
        }
        Lifecycle lifecycle = start(operation, correlationId, observationRegistry.getCurrentObservation());
        try (Observation.Scope ignored = lifecycle.observation.openScope()) {
            return work.get();
        } catch (RuntimeException | Error error) {
            lifecycle.error(error);
            throw error;
        } finally {
            lifecycle.finish(SignalType.ON_COMPLETE);
        }
    }

    private Lifecycle start(Operation operation, String correlationId, Observation parent) {
        Operation effective = operation == null ? Operation.UNKNOWN : operation;
        Observation observation = Observation.createNotStarted("orchestration.lifecycle", observationRegistry)
                .contextualName("orchestration " + effective.tag)
                .lowCardinalityKeyValue("operation", effective.tag);
        if (parent != null) {
            observation.parentObservation(parent);
        }
        if (correlationId != null && !correlationId.isBlank()) {
            observation.highCardinalityKeyValue("correlation.id", correlationId.trim());
        }
        return new Lifecycle(effective, observation.start(), System.nanoTime());
    }

    public enum Operation {
        INBOUND_TURN("inbound_turn", TraceScope.TURN),
        ROUTING("routing", null),
        SOURCE_RESOLUTION("source_resolution", null),
        PLANNER_CALL("planner_call", null),
        CAPABILITY_EXECUTE("capability_execute", TraceScope.SIDE_EFFECT),
        APPROVAL("approval", TraceScope.SIDE_EFFECT),
        TASK_CLAIM("task_claim", TraceScope.SIDE_EFFECT),
        TASK_RUN("task_run", TraceScope.SIDE_EFFECT),
        ARTIFACT_WRITE("artifact_write", TraceScope.SIDE_EFFECT),
        EVIDENCE_WRITE("evidence_write", TraceScope.SIDE_EFFECT),
        TERMINALIZATION("terminalization", TraceScope.SIDE_EFFECT),
        STREAM_EXECUTION("stream_execution", null),
        STREAM_PROJECTION("stream_projection", null),
        STREAM_REPLAY("stream_replay", null),
        UNKNOWN("unknown", null);

        private final String tag;
        private final TraceScope traceScope;

        Operation(String tag, TraceScope traceScope) {
            this.tag = tag;
            this.traceScope = traceScope;
        }

        public String tag() {
            return tag;
        }

        TraceScope traceScope() {
            return traceScope;
        }
    }

    public enum Outcome { SUCCEEDED, FAILED, CANCELLED }

    public enum TraceScope {
        TURN("turn"), SIDE_EFFECT("side_effect");

        private final String tag;

        TraceScope(String tag) {
            this.tag = tag;
        }
    }

    public enum TraceState {
        PRESENT("present"), MISSING("missing");

        private final String tag;

        TraceState(String tag) {
            this.tag = tag;
        }
    }

    private final class Lifecycle {
        private final Operation operation;
        private final Observation observation;
        private final long startedNanos;
        private final AtomicReference<Outcome> outcome = new AtomicReference<>(Outcome.SUCCEEDED);
        private final AtomicBoolean finished = new AtomicBoolean();

        private Lifecycle(Operation operation, Observation observation, long startedNanos) {
            this.operation = operation;
            this.observation = observation;
            this.startedNanos = startedNanos;
        }

        private void error(Throwable error) {
            outcome.set(Outcome.FAILED);
            observation.error(error);
        }

        private void finish(SignalType signalType) {
            if (!finished.compareAndSet(false, true)) return;
            if (signalType == SignalType.CANCEL) outcome.set(Outcome.CANCELLED);
            Outcome terminal = outcome.get();
            observation.lowCardinalityKeyValue("outcome", terminal.name().toLowerCase());
            recordTraceCoverage();
            observation.stop();
            Counter.builder("orchestration_lifecycle_total")
                    .tags("operation", operation.tag, "outcome", terminal.name().toLowerCase())
                    .register(meterRegistry).increment();
            Timer.builder("orchestration_lifecycle_duration")
                    .publishPercentileHistogram()
                    .tags("operation", operation.tag, "outcome", terminal.name().toLowerCase())
                    .register(meterRegistry)
                    .record(Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos)));
        }

        private void recordTraceCoverage() {
            if (operation.traceScope() == null) {
                return;
            }
            TracingContext tracing = observation.getContextView().get(TracingContext.class);
            Span span = tracing == null ? null : tracing.getSpan();
            boolean hasTrace = span != null
                    && span.context() != null
                    && span.context().traceId() != null
                    && !span.context().traceId().isBlank();
            TraceState state = hasTrace ? TraceState.PRESENT : TraceState.MISSING;
            Counter.builder("orchestration_trace_coverage_total")
                    .tags("scope", operation.traceScope().tag, "state", state.tag)
                    .register(meterRegistry)
                    .increment();
        }
    }
}
