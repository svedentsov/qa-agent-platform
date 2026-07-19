package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

class CanaryMetricsTest {

    @Test
    void springContextInjectsRegistryInsteadOfSelectingNoopConstructor() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(SimpleMeterRegistry.class, SimpleMeterRegistry::new);
            context.register(CanaryMetrics.class);
            context.refresh();

            CanaryMetrics metrics = context.getBean(CanaryMetrics.class);
            SimpleMeterRegistry registry = context.getBean(SimpleMeterRegistry.class);
            StepVerifier.create(metrics.observe(CanaryMetrics.Operation.EMERGENCY_STOP, Mono.just("stopped")))
                    .expectNext("stopped")
                    .verifyComplete();

            assertThat(registry.get("orchestration.canary.operations")
                    .tags("operation", "emergency_stop", "outcome", "succeeded")
                    .counter().count()).isEqualTo(1d);
        }
    }

    @Test
    void recordsOnlyBoundedOperationAndOutcomeLabels() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        CanaryMetrics metrics = new CanaryMetrics(registry);

        assertThat(registry.getMeters()).hasSize(
                CanaryMetrics.Operation.values().length * 3 * 2);
        assertThat(registry.get("orchestration.canary.operations")
                .tags("operation", "emergency_stop", "outcome", "succeeded")
                .counter().count()).isZero();

        StepVerifier.create(metrics.observe(CanaryMetrics.Operation.START, Mono.just("ok")))
                .expectNext("ok")
                .verifyComplete();
        StepVerifier.create(metrics.observe(
                        CanaryMetrics.Operation.ROLLBACK,
                        Mono.error(new IllegalStateException("token=SECRET_CANARY_METRIC"))))
                .expectError(IllegalStateException.class)
                .verify();

        assertThat(registry.get("orchestration.canary.operations")
                .tags("operation", "start", "outcome", "succeeded")
                .counter().count()).isEqualTo(1d);
        assertThat(registry.get("orchestration.canary.operations")
                .tags("operation", "rollback", "outcome", "failed")
                .counter().count()).isEqualTo(1d);
        assertThat(registry.getMeters().toString()).doesNotContain("SECRET_CANARY_METRIC");
    }
}
