package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import static org.mockito.Mockito.mock;

/**
 * Explicit test-only bindings for mandatory Push Quality ports.
 * Production has no silent metrics or telemetry fallback.
 */
public final class PushQualityPortTestDoubles {

    private PushQualityPortTestDoubles() {
    }

    public static PushQualityMetricsPort metrics() {
        return mock(PushQualityMetricsPort.class);
    }

    public static PushQualityTelemetryPort telemetry() {
        return new PassThroughTelemetry();
    }

    private static final class PassThroughTelemetry
        implements PushQualityTelemetryPort {

        @Override
        public <T> Mono<T> observe(
            Operation operation,
            DiagnosticContext diagnostic,
            Mono<T> work
        ) {
            if (operation == null || diagnostic == null) {
                throw new NullPointerException("telemetry coordinates are required");
            }
            return work == null ? Mono.empty() : work;
        }
    }
}
