package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort.ClaimedPublication;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationProcessor;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.CanonicalRunDecision;
import com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.Verdict;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushAgentOpsPublicationWorkerTest {

    private static final Duration LEASE = Duration.ofSeconds(6);
    private static final Duration RETRY = Duration.ofSeconds(1);

    @Test
    void longPublicationRenewsUntilCompletion() {
        PushAgentOpsPublicationProcessor processor = mock(
                PushAgentOpsPublicationProcessor.class
        );
        ClaimedPublication claim = claim();
        PushAgentOpsPublicationWorker worker = worker(processor);
        when(processor.claimNext("worker", LEASE))
                .thenReturn(Mono.just(claim));
        when(processor.renewLease(claim, LEASE))
                .thenReturn(Mono.just(true));
        when(processor.publish(claim)).thenReturn(Mono.defer(() ->
                Mono.delay(Duration.ofSeconds(7)).thenReturn(true)
        ));

        StepVerifier.withVirtualTime(worker::processNext)
                .thenAwait(Duration.ofSeconds(7))
                .expectNext(true)
                .verifyComplete();

        verify(processor, org.mockito.Mockito.atLeast(3))
                .renewLease(claim, LEASE);
    }

    @Test
    void neverEndingLostLeaseReleasesPollingForNextPublication() {
        PushAgentOpsPublicationProcessor processor = mock(
                PushAgentOpsPublicationProcessor.class
        );
        ClaimedPublication abandoned = claim();
        ClaimedPublication next = claim();
        PushAgentOpsPublicationWorker worker = worker(processor);
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean nextProcessed = new AtomicBoolean();
        when(processor.claimNext("worker", LEASE))
                .thenReturn(Mono.just(abandoned), Mono.just(next));
        when(processor.renewLease(abandoned, LEASE))
                .thenReturn(Mono.just(false));
        when(processor.publish(abandoned)).thenReturn(
                Mono.<Boolean>never()
                        .doOnCancel(() -> cancelled.set(true))
        );
        when(processor.publish(next)).thenReturn(Mono.fromSupplier(() -> {
            nextProcessed.set(true);
            return true;
        }));

        StepVerifier.withVirtualTime(worker::poll)
                .thenAwait(Duration.ofSeconds(8))
                .verifyComplete();

        assertThat(cancelled).isTrue();
        worker.poll().block(Duration.ofSeconds(2));
        assertThat(nextProcessed).isTrue();
        verify(processor, never()).retryOrFail(
                any(),
                any(),
                any(Integer.class)
        );
    }

    @Test
    void publisherFailureUsesBoundedRetryClassification() {
        PushAgentOpsPublicationProcessor processor = mock(
                PushAgentOpsPublicationProcessor.class
        );
        ClaimedPublication claim = claim();
        PushAgentOpsPublicationWorker worker = worker(processor);
        when(processor.claimNext("worker", LEASE))
                .thenReturn(Mono.just(claim));
        when(processor.publish(claim)).thenReturn(Mono.error(
                new IllegalStateException("private detail")
        ));
        when(processor.retryOrFail(claim, RETRY, 3))
                .thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(false)
                .verifyComplete();

        verify(processor).retryOrFail(claim, RETRY, 3);
    }

    private static PushAgentOpsPublicationWorker worker(
            PushAgentOpsPublicationProcessor processor
    ) {
        return new PushAgentOpsPublicationWorker(
                processor,
                new PushAgentOpsPublicationWorkerProperties(
                        true,
                        LEASE,
                        3,
                        RETRY
                ),
                "worker",
                mock(PushWorkerLeaseMetricsPort.class)
        );
    }

    private static ClaimedPublication claim() {
        UUID runId = UUID.randomUUID();
        return new ClaimedPublication(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "worker",
                Instant.parse("2026-08-01T13:02:00Z"),
                1,
                new CanonicalRunDecision(
                        UUID.randomUUID(),
                        runId,
                        runId,
                        null,
                        1,
                        new BigDecimal("91.500"),
                        Verdict.BLOCK,
                        4,
                        1,
                        0,
                        0,
                        3,
                        0,
                        "push-thresholds-v1",
                        "push-hard-gates-v1",
                        Instant.parse("2026-08-01T13:00:00Z")
                )
        );
    }
}
