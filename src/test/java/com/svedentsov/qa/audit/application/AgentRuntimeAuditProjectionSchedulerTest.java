package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeAuditProjectionSchedulerTest {

    @Test
    void publishesOnlyBoundedAggregateMetrics() {
        AgentRuntimeAuditProjector projector = mock(AgentRuntimeAuditProjector.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AgentRuntimeAuditProjectionMetrics metrics = new AgentRuntimeAuditProjectionMetrics(registry);
        when(projector.projectBatch(25)).thenReturn(Mono.just(
                new AgentRuntimeAuditProjector.ProjectionResult(2, 5)
        ));
        AgentRuntimeAuditProjectionScheduler scheduler =
                new AgentRuntimeAuditProjectionScheduler(projector, metrics, 25);

        StepVerifier.create(scheduler.poll()).verifyComplete();

        assertThat(registry.counter("audit.agent.runtime.projection.sources").count()).isEqualTo(2D);
        assertThat(registry.counter("audit.agent.runtime.projection.events").count()).isEqualTo(5D);
        assertThat(registry.getMeters()).allSatisfy(meter -> assertThat(meter.getId().getTags()).isEmpty());
    }
}
