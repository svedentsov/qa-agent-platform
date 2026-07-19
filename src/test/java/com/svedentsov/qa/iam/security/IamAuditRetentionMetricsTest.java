package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IamAuditRetentionMetricsTest {

    @Test
    void publishesOnlyAggregateExpiredAuditBacklog() {
        IamAuditRepository repository = mock(IamAuditRepository.class);
        when(repository.countOlderThan(any(Instant.class))).thenReturn(Mono.just(17L));
        IamSecurityProperties properties = new IamSecurityProperties();
        properties.getAudit().setRetentionDays(90);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        IamAuditRetentionMetrics metrics = new IamAuditRetentionMetrics(repository, properties, registry);

        StepVerifier.create(metrics.refreshNow())
                .expectNext(17L)
                .verifyComplete();

        assertThat(metrics.backlog()).isEqualTo(17L);
        assertThat(registry.get("iam.audit.retention.backlog").gauge().value()).isEqualTo(17d);
        assertThat(registry.getMeters()).allMatch(meter -> meter.getId().getTags().isEmpty());
        verify(repository).countOlderThan(any(Instant.class));
    }

    @Test
    void monitoringFailureIsCountedAndDoesNotBlockTheNextRefresh() {
        IamAuditRepository repository = mock(IamAuditRepository.class);
        when(repository.countOlderThan(any(Instant.class)))
                .thenReturn(Mono.error(new IllegalStateException("database unavailable")))
                .thenReturn(Mono.just(3L));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        IamAuditRetentionMetrics metrics = new IamAuditRetentionMetrics(
                repository, new IamSecurityProperties(), registry
        );

        StepVerifier.create(metrics.refreshScheduled())
                .expectError(IllegalStateException.class)
                .verify();
        StepVerifier.create(metrics.refreshScheduled())
                .verifyComplete();

        assertThat(registry.get("iam.audit.retention.monitoring.errors").counter().count()).isEqualTo(1d);
        assertThat(metrics.backlog()).isEqualTo(3L);
    }
}
