package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.application.PushExportProcessor;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushExportWorkerTest {

    private static final Instant NOW = Instant.parse("2026-07-28T10:00:00Z");

    @Test
    void longExportRenewsFencedLeaseUntilCompletion() {
        ExportRepository repository = mock(ExportRepository.class);
        PushExportProcessor processor = mock(PushExportProcessor.class);
        ClaimedExport claimed = claimed();
        PushExportWorker worker = worker(repository, processor);
        when(repository.claimNext(
                eq("worker-test"),
                eq(NOW),
                eq(Duration.ofSeconds(6))
        )).thenReturn(Mono.just(claimed));
        when(repository.renewLease(
                eq(claimed),
                eq(NOW),
                eq(Duration.ofSeconds(6))
        )).thenReturn(Mono.just(true));
        when(processor.process(claimed)).thenReturn(Mono.defer(() ->
                Mono.delay(Duration.ofSeconds(7)).thenReturn(true)
        ));

        StepVerifier.withVirtualTime(worker::processNext)
                .thenAwait(Duration.ofSeconds(7))
                .expectNext(true)
                .verifyComplete();

        verify(repository, atLeast(3)).renewLease(
                claimed,
                NOW,
                Duration.ofSeconds(6)
        );
    }

    @Test
    void lostLeaseAllowsNaturalCleanupWithoutStaleRetry() {
        ExportRepository repository = mock(ExportRepository.class);
        PushExportProcessor processor = mock(PushExportProcessor.class);
        ClaimedExport claimed = claimed();
        PushExportWorker worker = worker(repository, processor);
        Sinks.One<Boolean> processingFinished = Sinks.one();
        Sinks.One<Void> cleanupFinished = Sinks.one();
        AtomicBoolean cleanupStarted = new AtomicBoolean();
        AtomicBoolean processorCancelled = new AtomicBoolean();
        when(repository.claimNext(
                eq("worker-test"),
                eq(NOW),
                eq(Duration.ofSeconds(6))
        )).thenReturn(Mono.just(claimed));
        when(repository.renewLease(
                eq(claimed),
                eq(NOW),
                eq(Duration.ofSeconds(6))
        )).thenReturn(Mono.just(false));
        when(processor.process(claimed)).thenReturn(
                processingFinished.asMono()
                        .flatMap(ignored -> Mono.defer(() -> {
                            cleanupStarted.set(true);
                            return cleanupFinished.asMono().thenReturn(true);
                        }))
                        .doOnCancel(() -> processorCancelled.set(true))
        );
        StepVerifier.withVirtualTime(worker::processNext)
                .thenAwait(Duration.ofSeconds(2))
                .then(() -> {
                    assertThat(processorCancelled).isFalse();
                    verify(repository, never()).retry(
                            any(),
                            any(),
                            any(),
                            any()
                    );
                })
                .then(() -> assertThat(processingFinished.tryEmitValue(true))
                        .isEqualTo(Sinks.EmitResult.OK))
                .then(() -> {
                    assertThat(cleanupStarted).isTrue();
                    verify(repository, never()).retry(
                            any(),
                            any(),
                            any(),
                            any()
                    );
                })
                .then(() -> assertThat(cleanupFinished.tryEmitEmpty())
                        .isEqualTo(Sinks.EmitResult.OK))
                .expectNext(false)
                .verifyComplete();

        assertThat(processorCancelled).isFalse();
        verify(repository, never()).retry(any(), any(), any(), any());
        verify(repository, never()).fail(any(), any(), any());
    }

    @Test
    void neverEndingLostLeaseReleasesPollingForTheNextExport() {
        ExportRepository repository = mock(ExportRepository.class);
        PushExportProcessor processor = mock(PushExportProcessor.class);
        ClaimedExport abandoned = claimed();
        ClaimedExport next = claimed();
        PushExportWorker worker = worker(repository, processor);
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean nextProcessed = new AtomicBoolean();
        when(repository.claimNext(
                eq("worker-test"),
                eq(NOW),
                eq(Duration.ofSeconds(6))
        )).thenReturn(Mono.just(abandoned), Mono.just(next));
        when(repository.renewLease(
                abandoned,
                NOW,
                Duration.ofSeconds(6)
        )).thenReturn(Mono.just(false));
        when(processor.process(abandoned)).thenReturn(
                Mono.<Boolean>never()
                        .doOnCancel(() -> cancelled.set(true))
        );
        when(processor.process(next)).thenReturn(Mono.fromSupplier(() -> {
            nextProcessed.set(true);
            return true;
        }));

        StepVerifier.withVirtualTime(worker::poll)
                .thenAwait(Duration.ofSeconds(8))
                .verifyComplete();

        assertThat(cancelled).isTrue();
        worker.poll().block(Duration.ofSeconds(2));
        assertThat(nextProcessed).isTrue();
        verify(repository, never()).retry(any(), any(), any(), any());
        verify(repository, never()).fail(any(), any(), any());
    }

    @Test
    void permanentFailureIsFailedImmediatelyWithoutRetry() {
        ExportRepository repository = mock(ExportRepository.class);
        PushExportProcessor processor = mock(PushExportProcessor.class);
        ClaimedExport claimed = claimed();
        PushExportWorker worker = worker(repository, processor);
        when(repository.claimNext(any(), any(), any()))
                .thenReturn(Mono.just(claimed));
        when(processor.process(claimed)).thenReturn(Mono.error(
                new PushExportFailure(
                        "SOURCE_EXPIRED",
                        false,
                        "source expired"
                )
        ));
        when(repository.fail(claimed, "SOURCE_EXPIRED", NOW))
                .thenReturn(Mono.just(true));

        assertThat(worker.processNext().block()).isTrue();
        verify(repository).fail(claimed, "SOURCE_EXPIRED", NOW);
        verify(repository, never()).retry(any(), any(), any(), any());
    }

    private static PushExportWorker worker(
            ExportRepository repository,
            PushExportProcessor processor
    ) {
        return new PushExportWorker(
                repository,
                processor,
                new PushExportWorkerProperties(
                        true,
                        Duration.ofSeconds(6),
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(10)
                ),
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-test",
                new PushQualitySafeTelemetry(ObservationRegistry.NOOP),
                mock(PushWorkerLeaseMetricsPort.class)
        );
    }

    private static ClaimedExport claimed() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        ExportJob job = new ExportJob(
                UUID.randomUUID(),
                projectId,
                runId,
                "owner-1",
                ExportType.CORRECTED_CSV,
                ExportStatus.RUNNING,
                "a".repeat(64),
                null,
                null,
                null,
                0,
                0,
                "b".repeat(64),
                "c".repeat(64),
                null,
                Map.of(),
                1,
                "worker-test",
                leaseToken,
                NOW.plusSeconds(6),
                NOW.minusSeconds(1),
                null,
                null
        );
        return new ClaimedExport(
                job,
                "worker-test",
                leaseToken,
                null
        );
    }
}
