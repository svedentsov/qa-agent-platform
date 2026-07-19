package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRetentionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditRetentionServiceTest {

    @Test
    void refusesPurgeWithoutExactConfirmationBeforeDatabaseCall() {
        AuditRetentionRepository repository = mock(AuditRetentionRepository.class);
        AuditRetentionEventProjector projector = mock(AuditRetentionEventProjector.class);
        AuditRetentionService service = service(repository, projector, new SimpleMeterRegistry());

        StepVerifier.create(service.purge(new AuditRetentionPurgeRequest(
                        UUID.randomUUID(), "a".repeat(64), 1, "operator-1", "yes"
                )))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("confirmation"))
                .verify();

        verify(repository, never()).applyManifest(any(), any(), anyInt(), any());
    }

    @Test
    void recordsSuccessOnlyAfterReceiptWasProjected() {
        AuditRetentionRepository repository = mock(AuditRetentionRepository.class);
        AuditRetentionEventProjector projector = mock(AuditRetentionEventProjector.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditRetentionService service = service(repository, projector, registry);
        UUID manifestId = UUID.randomUUID();
        AuditRetentionPurgeReceipt receipt = new AuditRetentionPurgeReceipt(
                UUID.randomUUID(), manifestId, "SYSTEM_OPERATION", 2,
                Instant.parse("2026-07-01T00:00:00Z"), 3, "b".repeat(64),
                "operator-1", Instant.parse("2026-07-16T00:00:00Z")
        );
        when(repository.applyManifest(manifestId, "b".repeat(64), 3, "operator-1"))
                .thenReturn(Mono.just(receipt));
        when(projector.project(receipt)).thenReturn(Mono.empty());

        StepVerifier.create(service.purge(new AuditRetentionPurgeRequest(
                        manifestId, "b".repeat(64), 3, "operator-1",
                        AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION
                )))
                .assertNext(actual -> assertThat(actual).isEqualTo(receipt))
                .verifyComplete();

        verify(projector).project(receipt);
        assertThat(registry.get("audit.retention.completed").counter().count()).isEqualTo(1);
        assertThat(registry.get("audit.retention.deleted.events").counter().count()).isEqualTo(3);
    }

    @Test
    void validatesDryRunBoundsBeforeCallingExecuteOnlyFunction() {
        AuditRetentionRepository repository = mock(AuditRetentionRepository.class);
        AuditRetentionService service = service(
                repository, mock(AuditRetentionEventProjector.class), new SimpleMeterRegistry()
        );

        StepVerifier.create(service.dryRun(new AuditRetentionDryRunRequest(
                        "SYSTEM_OPERATION", 5001, "operator-1", Duration.ofHours(1)
                )))
                .expectError(IllegalArgumentException.class)
                .verify();

        verify(repository, never()).prepareManifest(any(), anyInt(), any(), any());
    }

    private AuditRetentionService service(
            AuditRetentionRepository repository,
            AuditRetentionEventProjector projector,
            SimpleMeterRegistry registry
    ) {
        return new AuditRetentionService(repository, projector, new AuditOperationsMetrics(registry));
    }
}
