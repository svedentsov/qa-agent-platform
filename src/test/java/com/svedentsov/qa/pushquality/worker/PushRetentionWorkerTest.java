package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushRetentionFailure;
import com.svedentsov.qa.pushquality.application.PushRetentionPort;
import com.svedentsov.qa.pushquality.application.PushRetentionProcessor;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.SyncResult;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.svedentsov.qa.pushquality.domain.PushRetentionContracts.POLICY_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRetentionWorkerTest {

    private static final Instant NOW =
            Instant.parse("2026-07-28T09:00:00Z");
    private static final Duration LEASE = Duration.ofMinutes(2);

    @Test
    void cycleIsBoundedAndIncludesOrphanScavenging() {
        PushRetentionPort retention = mock(PushRetentionPort.class);
        PushRetentionProcessor processor = mock(PushRetentionProcessor.class);
        PushRetentionWorkerProperties properties = properties();
        ClaimedWork work = work(1);
        when(processor.syncDue(500))
                .thenReturn(Mono.just(new SyncResult(
                        1, 0, 0, 0, 0, 0, 0
                )));
        when(retention.claimNext("retention-test", NOW, LEASE))
                .thenReturn(Mono.just(work), Mono.empty());
        when(processor.process(work, 500, LEASE))
                .thenReturn(Mono.just(true));
        when(processor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        )).thenReturn(Mono.just(2));
        PushRetentionWorker worker = worker(
                retention,
                processor,
                properties
        );

        StepVerifier.create(worker.runCycle())
                .expectNext(3)
                .verifyComplete();

        verify(processor).syncDue(500);
        verify(processor).process(work, 500, LEASE);
        verify(processor).scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        );
    }

    @Test
    void cleanupFailureIsPersistedWithBoundedBackoff() {
        PushRetentionPort retention = mock(PushRetentionPort.class);
        PushRetentionProcessor processor = mock(PushRetentionProcessor.class);
        ClaimedWork work = work(2);
        when(retention.claimNext("retention-test", NOW, LEASE))
                .thenReturn(Mono.just(work));
        when(processor.process(work, 500, LEASE))
                .thenReturn(Mono.error(new PushRetentionFailure(
                        "RETENTION_ARTIFACT_STALLED",
                        "stalled"
                )));
        when(retention.retry(
                work,
                "RETENTION_ARTIFACT_STALLED",
                Duration.ofMinutes(2),
                NOW
        )).thenReturn(Mono.just(true));
        PushRetentionWorker worker = worker(
                retention,
                processor,
                properties()
        );

        assertThat(worker.processNext().block()).isTrue();

        verify(retention).retry(
                work,
                "RETENTION_ARTIFACT_STALLED",
                Duration.ofMinutes(2),
                NOW
        );
    }

    @Test
    void leaseLossStillLetsTheCycleInspectAnotherClaim() {
        PushRetentionPort retention = mock(PushRetentionPort.class);
        PushRetentionProcessor processor = mock(PushRetentionProcessor.class);
        ClaimedWork first = work(1);
        ClaimedWork second = work(2);
        when(retention.claimNext("retention-test", NOW, LEASE))
                .thenReturn(
                        Mono.just(first),
                        Mono.just(second),
                        Mono.empty()
                );
        when(processor.syncDue(500))
                .thenReturn(Mono.just(new SyncResult(
                        0, 0, 0, 0, 0, 0, 0
                )));
        when(processor.process(first, 500, LEASE))
                .thenReturn(Mono.error(new PushRetentionFailure(
                        "RETENTION_LEASE_LOST",
                        "lost"
                )));
        when(retention.retry(
                first,
                "RETENTION_LEASE_LOST",
                Duration.ofMinutes(1),
                NOW
        )).thenReturn(Mono.just(false));
        when(processor.process(second, 500, LEASE))
                .thenReturn(Mono.just(true));
        when(processor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        )).thenReturn(Mono.just(0));
        PushRetentionWorker worker = worker(
                retention,
                processor,
                properties()
        );

        assertThat(worker.runCycle().block()).isEqualTo(2);
        verify(processor).process(second, 500, LEASE);
    }

    @Test
    void neverEndingLostLeaseIsCancelledAndCycleProcessesNextClaim() {
        PushRetentionPort retention = mock(PushRetentionPort.class);
        PushRetentionProcessor processor = mock(PushRetentionProcessor.class);
        Duration shortLease = Duration.ofSeconds(6);
        ClaimedWork first = work(1, shortLease);
        ClaimedWork second = work(2, shortLease);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(processor.syncDue(500))
                .thenReturn(Mono.just(new SyncResult(
                        0, 0, 0, 0, 0, 0, 0
                )));
        when(retention.claimNext("retention-test", NOW, shortLease))
                .thenReturn(
                        Mono.just(first),
                        Mono.just(second),
                        Mono.empty()
                );
        when(retention.renewLease(first, NOW, shortLease))
                .thenReturn(Mono.just(false));
        when(processor.process(first, 500, shortLease))
                .thenReturn(Mono.<Boolean>never()
                        .doOnCancel(() -> cancelled.set(true)));
        when(processor.process(second, 500, shortLease))
                .thenReturn(Mono.just(true));
        when(processor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        )).thenReturn(Mono.just(0));
        PushRetentionWorker worker = worker(
                retention,
                processor,
                properties(shortLease)
        );

        StepVerifier.withVirtualTime(worker::runCycle)
                .thenAwait(Duration.ofSeconds(8))
                .expectNext(2)
                .verifyComplete();

        assertThat(cancelled).isTrue();
        verify(processor).process(second, 500, shortLease);
        verify(retention, never()).retry(
                org.mockito.ArgumentMatchers.eq(first),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void propertiesRejectUnboundedCleanup() {
        assertThatThrownBy(() -> new PushRetentionWorkerProperties(
                true,
                Duration.ofMinutes(15),
                Duration.ofMinutes(1),
                501,
                500,
                LEASE,
                10,
                Duration.ofMinutes(1),
                Duration.ofHours(1),
                Duration.ofHours(24)
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new PushRetentionWorkerProperties(
                true,
                Duration.ofMinutes(15),
                Duration.ofMinutes(1),
                500,
                500,
                Duration.ofSeconds(4),
                10,
                Duration.ofMinutes(1),
                Duration.ofHours(1),
                Duration.ofHours(24)
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static PushRetentionWorker worker(
            PushRetentionPort retention,
            PushRetentionProcessor processor,
            PushRetentionWorkerProperties properties
    ) {
        return new PushRetentionWorker(
                retention,
                processor,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "retention-test",
                mock(PushWorkerLeaseMetricsPort.class)
        );
    }

    private static PushRetentionWorkerProperties properties() {
        return properties(LEASE);
    }

    private static PushRetentionWorkerProperties properties(
            Duration lease
    ) {
        return new PushRetentionWorkerProperties(
                true,
                Duration.ofMinutes(15),
                Duration.ofMinutes(1),
                500,
                500,
                lease,
                10,
                Duration.ofMinutes(1),
                Duration.ofHours(1),
                Duration.ofHours(24)
        );
    }

    private static ClaimedWork work(int attempt) {
        return work(attempt, LEASE);
    }

    private static ClaimedWork work(
            int attempt,
            Duration lease
    ) {
        return new ClaimedWork(
                UUID.randomUUID(),
                POLICY_VERSION,
                WorkType.TERMINAL_SOURCE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                WorkPhase.SOURCE_EXPIRED,
                0,
                attempt,
                "retention-test",
                UUID.randomUUID(),
                NOW.plus(lease)
        );
    }
}
