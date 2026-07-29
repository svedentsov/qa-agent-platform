package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushRowEvaluationWorkPort;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationProcessor;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetrySchedule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowEvaluationWorkerTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T10:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(6);

    private PushRowEvaluationWorkPort jobs;
    private PushRowEvaluationProcessor processor;
    private PushRowEvaluationWorker worker;

    @BeforeEach
    void setUp() {
        jobs = mock(PushRowEvaluationWorkPort.class);
        processor = mock(PushRowEvaluationProcessor.class);
        worker = new PushRowEvaluationWorker(
                jobs,
                processor,
                new PushEvaluationWorkerProperties(
                        true,
                        LEASE,
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(10),
                        2
                ),
                Clock.fixed(NOW, ZoneOffset.UTC),
                "row-worker-1"
        );
    }

    @Test
    void selectsItsProductionConstructorForSpring() {
        var selected = Arrays.stream(
                        PushRowEvaluationWorker.class
                                .getDeclaredConstructors()
                )
                .filter(constructor -> constructor.isAnnotationPresent(
                        Autowired.class
                ))
                .toList();

        assertThat(selected).singleElement()
                .satisfies(constructor ->
                        assertThat(constructor.getParameterCount())
                                .isEqualTo(4));
    }

    @Test
    void completesExactlyTheClaimedRevision() {
        ClaimedJob job = job(1);
        Completion completion = mock(Completion.class);
        when(jobs.claimNext("row-worker-1", NOW, LEASE))
                .thenReturn(Mono.just(job));
        when(processor.process(job)).thenReturn(Mono.just(completion));
        when(jobs.complete(job, completion)).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).complete(job, completion);
        verify(jobs, never()).scheduleRetry(any(), any());
        verify(jobs, never()).fail(any(), any(), any());
    }

    @Test
    void schedulesBoundedRetryForRetryableStageFailure() {
        ClaimedJob job = job(2);
        when(jobs.claimNext("row-worker-1", NOW, LEASE))
                .thenReturn(Mono.just(job));
        when(processor.process(job)).thenReturn(Mono.error(
                new StageFailure("ROW_ARTIFACT_READ_TRANSIENT", true)
        ));
        when(jobs.scheduleRetry(any(), any()))
                .thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        ArgumentCaptor<RetrySchedule> schedule =
                ArgumentCaptor.forClass(RetrySchedule.class);
        verify(jobs).scheduleRetry(
                org.mockito.ArgumentMatchers.eq(job),
                schedule.capture()
        );
        assertThat(schedule.getValue().failureCode())
                .isEqualTo("ROW_ARTIFACT_READ_TRANSIENT");
        assertThat(schedule.getValue().delay())
                .isEqualTo(Duration.ofSeconds(2));
        assertThat(schedule.getValue().failedAt()).isEqualTo(NOW);
        verify(jobs, never()).fail(any(), any(), any());
    }

    @Test
    void failsPermanentErrorWithoutRetry() {
        ClaimedJob job = job(1);
        when(jobs.claimNext("row-worker-1", NOW, LEASE))
                .thenReturn(Mono.just(job));
        when(processor.process(job)).thenReturn(Mono.error(
                new StageFailure("ROW_SOURCE_SNAPSHOT_MISMATCH", false)
        ));
        when(jobs.fail(
                job,
                "ROW_SOURCE_SNAPSHOT_MISMATCH",
                NOW
        )).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).fail(
                job,
                "ROW_SOURCE_SNAPSHOT_MISMATCH",
                NOW
        );
        verify(jobs, never()).scheduleRetry(any(), any());
    }

    @Test
    void leaseLossNeverCompletesRetriesOrFailsTheStaleClaim() {
        ClaimedJob job = job(1);
        ClaimedJob next = job(1);
        Completion nextCompletion = mock(Completion.class);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(jobs.claimNext("row-worker-1", NOW, LEASE))
                .thenReturn(Mono.just(job), Mono.just(next));
        when(processor.process(job)).thenReturn(Mono.<Completion>never()
                .doOnCancel(() -> cancelled.set(true)));
        when(processor.process(next)).thenReturn(Mono.just(nextCompletion));
        when(jobs.complete(next, nextCompletion))
                .thenReturn(Mono.just(true));
        when(jobs.renewLease(job, NOW, LEASE))
                .thenReturn(Mono.just(false));

        StepVerifier.withVirtualTime(worker::poll)
                .thenAwait(Duration.ofSeconds(8))
                .verifyComplete();

        assertThat(cancelled).isTrue();
        StepVerifier.create(worker.poll()).verifyComplete();
        verify(jobs).complete(next, nextCompletion);
        verify(jobs, never()).complete(eq(job), any());
        verify(jobs, never()).scheduleRetry(any(), any());
        verify(jobs, never()).fail(any(), any(), any());
    }

    private static ClaimedJob job(int attemptNumber) {
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        Resource resource = new Resource(
                UUID.randomUUID(),
                runId,
                rowId,
                rowId,
                UUID.randomUUID(),
                2,
                RowEvaluationStatus.EVALUATING,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                5,
                1,
                attemptNumber - 1
        );
        return new ClaimedJob(
                UUID.randomUUID(),
                runId,
                resource,
                1,
                "a".repeat(64),
                "b".repeat(64),
                UUID.randomUUID(),
                runId,
                "private/row-revision.enc",
                1,
                "push-deterministic-rules-v1",
                "c".repeat(64),
                "push-semantic-initial-prompts-v1",
                "push-semantic-rubrics-v1",
                "gpt-oss-20b-local-v1",
                "d".repeat(64),
                "gpt-oss-20b-ru-v1",
                "push-remediation-v1",
                UUID.randomUUID(),
                "PROMO",
                "ru-RU",
                "android-v1",
                NOW.plusSeconds(3_600),
                "row-worker-1",
                UUID.randomUUID(),
                NOW.plus(LEASE),
                1,
                attemptNumber
        );
    }
}
