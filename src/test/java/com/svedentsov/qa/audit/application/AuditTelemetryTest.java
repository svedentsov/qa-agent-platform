package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditCategory;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

class AuditTelemetryTest {

    @Test
    void ingestionAndQueryMetricsUseOnlyClosedAggregateDimensions() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditIngestionMetrics ingestion = new AuditIngestionMetrics(registry);
        AuditQueryMetrics queries = new AuditQueryMetrics(registry);

        ingestion.appended(AuditCategory.SECURITY_ACCESS);
        ingestion.appendFailed();
        ingestion.rejected();
        StepVerifier.create(queries.record(Mono.just("ok"))).expectNext("ok").verifyComplete();
        StepVerifier.create(queries.record(Mono.error(new IllegalStateException("failed"))))
                .expectError().verify();

        assertThat(registry.get("audit.events.appended").tag("category", "SECURITY_ACCESS")
                .counter().count()).isEqualTo(1.0d);
        assertThat(registry.get("audit.event.append.failures").counter().count()).isEqualTo(1.0d);
        assertThat(registry.get("audit.events.rejected").counter().count()).isEqualTo(1.0d);
        assertThat(registry.get("audit.event.append.in.flight").gauge().value()).isZero();
        assertThat(registry.get("audit.query.duration").timer().count()).isEqualTo(2L);
        assertThat(registry.get("audit.query.failures").counter().count()).isEqualTo(1.0d);
        registry.getMeters().forEach(meter -> assertThat(meter.getId().getTags())
                .allSatisfy(tag -> assertThat(tag.getKey()).isEqualTo("category")));
    }

    @Test
    void appendConcurrencyGaugeTracksSubscriptionsCompletionFailureAndCancellation() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditIngestionMetrics ingestion = new AuditIngestionMetrics(registry);
        Sinks.Empty<Void> first = Sinks.empty();
        Sinks.Empty<Void> second = Sinks.empty();

        var firstSubscription = ingestion.trackAppend(first.asMono()).subscribe();
        var secondSubscription = ingestion.trackAppend(second.asMono()).subscribe();
        assertThat(registry.get("audit.event.append.in.flight").gauge().value()).isEqualTo(2.0d);

        first.tryEmitEmpty();
        assertThat(registry.get("audit.event.append.in.flight").gauge().value()).isEqualTo(1.0d);

        secondSubscription.dispose();
        assertThat(registry.get("audit.event.append.in.flight").gauge().value()).isZero();

        StepVerifier.create(ingestion.trackAppend(Mono.error(new IllegalStateException("failed"))))
                .expectError(IllegalStateException.class)
                .verify();
        assertThat(registry.get("audit.event.append.in.flight").gauge().value()).isZero();
        firstSubscription.dispose();
    }
}
