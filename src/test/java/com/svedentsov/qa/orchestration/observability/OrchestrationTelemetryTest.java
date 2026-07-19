package com.svedentsov.qa.orchestration.observability;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrchestrationTelemetryTest {

    @Test
    void propagatesObservationAndRecordsBoundedSuccessOutcome() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(ObservationRegistry.create(), meters);

        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.PLANNER_CALL,
                        "tenant-controlled-correlation",
                        Mono.deferContextual(context -> Mono.just(
                                context.hasKey(ObservationThreadLocalAccessor.KEY)
                        ))
                ))
                .expectNext(true)
                .verifyComplete();

        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "planner_call", "outcome", "succeeded")
                .counter().count()).isEqualTo(1.0);
        assertThat(meters.getMeters()).noneMatch(meter -> meter.getId().getTags().stream()
                .anyMatch(tag -> tag.getValue().contains("tenant-controlled")));
    }

    @Test
    void nestedReactiveOperationKeepsTheOuterObservationAsItsParent() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ObservationRegistry observations = ObservationRegistry.create();
        List<Observation.Context> started = new CopyOnWriteArrayList<>();
        observations.observationConfig().observationHandler(
                new io.micrometer.observation.ObservationHandler<Observation.Context>() {
                    @Override
                    public void onStart(Observation.Context context) {
                        started.add(context);
                    }

                    @Override
                    public boolean supportsContext(Observation.Context context) {
                        return true;
                    }
                });
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(observations, meters);

        Mono<String> nested = telemetry.observeMono(
                OrchestrationTelemetry.Operation.PLANNER_CALL,
                "nested",
                Mono.just("planned")
        );
        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.INBOUND_TURN,
                        "turn",
                        nested
                ))
                .expectNext("planned")
                .verifyComplete();

        assertThat(started).hasSize(2);
        assertThat(started.get(0).getParentObservation()).isNull();
        assertThat(started.get(1).getParentObservation()).isNotNull();
        assertThat(started.get(1).getParentObservation().getContextView()).isSameAs(started.get(0));
    }

    @Test
    void classifiesFailureAndCancellation() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(ObservationRegistry.create(), meters);

        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.CAPABILITY_EXECUTE,
                        "trace-1",
                        Mono.error(new IllegalStateException("failed"))))
                .expectError(IllegalStateException.class)
                .verify();
        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.TASK_RUN,
                        "trace-2",
                        Mono.never()))
                .thenCancel()
                .verify();

        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "capability_execute", "outcome", "failed")
                .counter().count()).isEqualTo(1.0);
        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "task_run", "outcome", "cancelled")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void recordsRealSpanCoverageSeparatelyForTurnsAndSideEffects() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ObservationRegistry observations = ObservationRegistry.create();
        Span span = mock(Span.class);
        TraceContext trace = mock(TraceContext.class);
        when(span.context()).thenReturn(trace);
        when(trace.traceId()).thenReturn("0123456789abcdef0123456789abcdef");
        observations.observationConfig().observationHandler(
                new io.micrometer.observation.ObservationHandler<io.micrometer.observation.Observation.Context>() {
            @Override
            public void onStart(io.micrometer.observation.Observation.Context context) {
                context.computeIfAbsent(TracingContext.class, ignored -> new TracingContext()).setSpan(span);
            }

            @Override
            public boolean supportsContext(io.micrometer.observation.Observation.Context context) {
                return true;
            }
        });
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(observations, meters);

        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.INBOUND_TURN, "turn", Mono.just("ok")))
                .expectNext("ok")
                .verifyComplete();
        assertThat(telemetry.observeSupplier(
                OrchestrationTelemetry.Operation.ARTIFACT_WRITE, "artifact", () -> "stored"))
                .isEqualTo("stored");

        assertThat(meters.get("orchestration_trace_coverage_total")
                .tags("scope", "turn", "state", "present").counter().count()).isEqualTo(1.0);
        assertThat(meters.get("orchestration_trace_coverage_total")
                .tags("scope", "side_effect", "state", "present").counter().count()).isEqualTo(1.0);
    }

    @Test
    void missingSpanIsMeasuredInsteadOfBeingCountedAsCovered() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(ObservationRegistry.create(), meters);

        StepVerifier.create(telemetry.observeMono(
                        OrchestrationTelemetry.Operation.INBOUND_TURN, "turn", Mono.just("ok")))
                .expectNext("ok")
                .verifyComplete();

        assertThat(meters.get("orchestration_trace_coverage_total")
                .tags("scope", "turn", "state", "missing").counter().count()).isEqualTo(1.0);
        assertThat(meters.find("orchestration_trace_coverage_total")
                .tags("scope", "turn", "state", "present").counter()).isNull();
    }

    @Test
    void rejectsOperationTagValuesBeyondDeclaredBudget() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OrchestrationMetricCardinalityConfiguration filters = new OrchestrationMetricCardinalityConfiguration();
        meters.config().meterFilter(filters.orchestrationOperationCardinalityLimit());

        int budget = OrchestrationTelemetry.Operation.values().length;
        for (int index = 0; index < budget + 5; index++) {
            meters.counter("orchestration_lifecycle_guard_probe", "operation", "value-" + index).increment();
        }

        assertThat(meters.getMeters()).hasSize(budget);
    }

    @Test
    void rejectsUnknownTagKeysAndCapsUnderscoreAndDottedMetricSeriesTogether() {
        OrchestrationMetricCardinalityConfiguration filters = new OrchestrationMetricCardinalityConfiguration();
        SimpleMeterRegistry tagged = new SimpleMeterRegistry();
        tagged.config().meterFilter(filters.orchestrationAllowedTagKeys());

        tagged.counter("orchestration_lifecycle_guard", "tenantId", "unbounded").increment();
        tagged.counter("unrelated_metric", "tenantId", "allowed-outside-orchestration").increment();

        assertThat(tagged.find("orchestration_lifecycle_guard").counter()).isNull();
        assertThat(tagged.find("unrelated_metric").counter()).isNotNull();

        SimpleMeterRegistry bounded = new SimpleMeterRegistry();
        filters.orchestrationTotalSeriesLimit().customize(bounded);
        bounded.counter("orchestration.canary.guard", "operation", "start").increment();
        for (int index = 1; index < OrchestrationMetricCardinalityConfiguration.MAX_ORCHESTRATION_METER_SERIES; index++) {
            bounded.counter("orchestration_guard_" + index, "queue", "queue-" + index).increment();
        }
        bounded.counter("orchestration.guard.overflow", "operation", "overflow").increment();

        assertThat(bounded.getMeters())
                .hasSize(OrchestrationMetricCardinalityConfiguration.MAX_ORCHESTRATION_METER_SERIES);
        assertThat(bounded.find("orchestration.guard.overflow").counter()).isNull();
    }

    @Test
    void totalSeriesBudgetIsIndependentForEveryExportRegistry() {
        OrchestrationMetricCardinalityConfiguration filters = new OrchestrationMetricCardinalityConfiguration();
        SimpleMeterRegistry compositeLike = new SimpleMeterRegistry();
        SimpleMeterRegistry exporter = new SimpleMeterRegistry();
        exporter.config().commonTags("application", "qa-agent-platform");
        filters.orchestrationTotalSeriesLimit().customize(compositeLike);
        filters.orchestrationTotalSeriesLimit().customize(exporter);

        for (int index = 0; index < OrchestrationMetricCardinalityConfiguration.MAX_ORCHESTRATION_METER_SERIES; index++) {
            String name = "orchestration_registry_guard_" + index;
            compositeLike.counter(name, "operation", "probe").increment();
            exporter.counter(name, "operation", "probe").increment();
        }

        assertThat(compositeLike.getMeters())
                .hasSize(OrchestrationMetricCardinalityConfiguration.MAX_ORCHESTRATION_METER_SERIES);
        assertThat(exporter.getMeters())
                .hasSize(OrchestrationMetricCardinalityConfiguration.MAX_ORCHESTRATION_METER_SERIES);
    }

    @Test
    void coversFluxUnknownNullWorkAndSynchronousSupplierBoundaries() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        OrchestrationTelemetry telemetry = new OrchestrationTelemetry(ObservationRegistry.create(), meters);

        StepVerifier.create(telemetry.observeFlux(
                        OrchestrationTelemetry.Operation.STREAM_REPLAY, null, Flux.just("a", "b")))
                .expectNext("a", "b")
                .verifyComplete();
        StepVerifier.create(telemetry.observeMono(null, null, null)).verifyComplete();
        assertThat(telemetry.observeSupplier(OrchestrationTelemetry.Operation.ARTIFACT_WRITE, "trace", () -> "ok"))
                .isEqualTo("ok");
        assertThatThrownBy(() -> telemetry.observeSupplier(
                OrchestrationTelemetry.Operation.EVIDENCE_WRITE, "trace", () -> {
                    throw new IllegalArgumentException("boom");
                })).isInstanceOf(IllegalArgumentException.class);

        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "unknown", "outcome", "succeeded").counter().count()).isEqualTo(1.0);
        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "evidence_write", "outcome", "failed").counter().count()).isEqualTo(1.0);
    }

    @Test
    void noopTelemetryReturnsPublishersAndSupplierWithoutInstrumentation() {
        OrchestrationTelemetry telemetry = OrchestrationTelemetry.noop();
        StepVerifier.create(telemetry.observeMono(null, null, Mono.just("mono"))).expectNext("mono").verifyComplete();
        StepVerifier.create(telemetry.observeFlux(null, null, Flux.just("flux"))).expectNext("flux").verifyComplete();
        StepVerifier.create(telemetry.observeMono(null, null, null)).verifyComplete();
        StepVerifier.create(telemetry.observeFlux(null, null, null)).verifyComplete();
        assertThat(telemetry.observeSupplier(null, null, () -> "supplier")).isEqualTo("supplier");
    }
}
