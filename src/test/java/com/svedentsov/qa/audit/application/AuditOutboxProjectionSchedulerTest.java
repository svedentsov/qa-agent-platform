package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditOutboxHealthSnapshot;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditOutboxProjectionSchedulerTest {

    @Test
    void projectsAndRefreshesOnlyAggregateLowCardinalityMetrics() {
        AuditOutboxProjector projector = mock(AuditOutboxProjector.class);
        AuditOutboxRepository repository = mock(AuditOutboxRepository.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditOutboxMetrics metrics = new AuditOutboxMetrics(registry);
        when(projector.projectBatch(anyString(), org.mockito.ArgumentMatchers.eq(25),
                org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(20))))
                .thenReturn(Mono.just(3L));
        when(repository.healthSnapshot()).thenReturn(Mono.just(
                new AuditOutboxHealthSnapshot(7, 2, 1, 42)
        ));
        AuditOutboxProjectionScheduler scheduler = new AuditOutboxProjectionScheduler(
                projector, repository, metrics, 25, Duration.ofSeconds(20)
        );

        StepVerifier.create(scheduler.poll()).verifyComplete();

        assertThat(registry.counter("audit.outbox.projected").count()).isEqualTo(3D);
        assertThat(registry.get("audit.outbox.claimable").gauge().value()).isEqualTo(7D);
        assertThat(registry.getMeters())
                .allSatisfy(meter -> assertThat(meter.getId().getTags()).isEmpty());
    }
}
