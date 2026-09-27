package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunProcessor;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Result;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Retry;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorRerunWorkerTest {

    private static final Instant NOW = Instant.parse("2026-09-27T12:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(6);

    @Test
    void sweepsExpiredTargetsBeforeClaimAndCompletesUnderFencedLease() {
        PushEvaluatorRerunPort operations = mock(PushEvaluatorRerunPort.class);
        PushEvaluatorRerunProcessor processor = mock(PushEvaluatorRerunProcessor.class);
        PushWorkerLeaseMetricsPort leaseMetrics =
            mock(PushWorkerLeaseMetricsPort.class);
        ClaimedTarget target = target(1);
        PushEvaluatorRerunWorker worker = worker(
            operations, processor, leaseMetrics, 3
        );
        when(operations.expireDueTargets(NOW, 100)).thenReturn(Mono.just(0));
        doReturn(Mono.just(target)).when(operations)
            .claimNext("worker-test", NOW, LEASE);
        when(processor.process(target)).thenReturn(Mono.just(envelope()));
        when(operations.complete(eq(target), any(Result.class)))
            .thenReturn(Mono.just(true));
        when(operations.queueSnapshot()).thenReturn(Mono.empty());

        StepVerifier.create(worker.processNext())
            .expectNext(true)
            .verifyComplete();

        var ordered = inOrder(operations);
        ordered.verify(operations).expireDueTargets(NOW, 100);
        ordered.verify(operations).claimNext("worker-test", NOW, LEASE);
        verify(operations).complete(eq(target), any(Result.class));
        verify(operations, never()).scheduleRetry(any(), any());
        verify(operations, never()).fail(any(), any(), any());
    }

    @Test
    void retryableStageFailureUsesBoundedExponentialDelay() {
        PushEvaluatorRerunPort operations = mock(PushEvaluatorRerunPort.class);
        PushEvaluatorRerunProcessor processor = mock(PushEvaluatorRerunProcessor.class);
        ClaimedTarget target = target(2);
        PushEvaluatorRerunWorker worker = worker(
            operations, processor, mock(PushWorkerLeaseMetricsPort.class), 3
        );
        when(operations.expireDueTargets(NOW, 100)).thenReturn(Mono.just(0));
        when(operations.claimNext(any(), any(), any()))
            .thenReturn(Mono.just(target));
        when(processor.process(target)).thenReturn(Mono.error(
            new StageFailure("TEMPORARY_EVALUATOR_FAILURE", true)
        ));
        when(operations.scheduleRetry(eq(target), any(Retry.class)))
            .thenReturn(Mono.just(true));
        when(operations.queueSnapshot()).thenReturn(Mono.empty());

        assertThat(worker.processNext().block()).isTrue();

        verify(operations).scheduleRetry(
            target,
            new Retry(
                "TEMPORARY_EVALUATOR_FAILURE",
                Duration.ofSeconds(2),
                NOW
            )
        );
        verify(operations, never()).fail(any(), any(), any());
    }

    @Test
    void permanentStageFailureFailsWithoutRetry() {
        PushEvaluatorRerunPort operations = mock(PushEvaluatorRerunPort.class);
        PushEvaluatorRerunProcessor processor = mock(PushEvaluatorRerunProcessor.class);
        ClaimedTarget target = target(1);
        PushEvaluatorRerunWorker worker = worker(
            operations, processor, mock(PushWorkerLeaseMetricsPort.class), 3
        );
        when(operations.expireDueTargets(NOW, 100)).thenReturn(Mono.just(0));
        when(operations.claimNext(any(), any(), any()))
            .thenReturn(Mono.just(target));
        when(processor.process(target)).thenReturn(Mono.error(
            new StageFailure("EVALUATOR_RERUN_SOURCE_UNAVAILABLE", false)
        ));
        when(operations.fail(
            target, "EVALUATOR_RERUN_SOURCE_UNAVAILABLE", NOW
        )).thenReturn(Mono.just(true));
        when(operations.queueSnapshot()).thenReturn(Mono.empty());

        assertThat(worker.processNext().block()).isTrue();

        verify(operations).fail(
            target, "EVALUATOR_RERUN_SOURCE_UNAVAILABLE", NOW
        );
        verify(operations, never()).scheduleRetry(any(), any());
    }

    @Test
    void exhaustedRetryableFailureFailsAndRecordsRetryExhaustion() {
        PushEvaluatorRerunPort operations = mock(PushEvaluatorRerunPort.class);
        PushEvaluatorRerunProcessor processor = mock(PushEvaluatorRerunProcessor.class);
        PushWorkerLeaseMetricsPort leaseMetrics =
            mock(PushWorkerLeaseMetricsPort.class);
        ClaimedTarget target = target(3);
        PushEvaluatorRerunWorker worker = worker(
            operations, processor, leaseMetrics, 3
        );
        when(operations.expireDueTargets(NOW, 100)).thenReturn(Mono.just(0));
        when(operations.claimNext(any(), any(), any()))
            .thenReturn(Mono.just(target));
        when(processor.process(target)).thenReturn(Mono.error(
            new StageFailure("TEMPORARY_EVALUATOR_FAILURE", true)
        ));
        when(operations.fail(target, "TEMPORARY_EVALUATOR_FAILURE", NOW))
            .thenReturn(Mono.just(true));
        when(operations.queueSnapshot()).thenReturn(Mono.empty());

        assertThat(worker.processNext().block()).isTrue();

        verify(operations).fail(target, "TEMPORARY_EVALUATOR_FAILURE", NOW);
        verify(operations, never()).scheduleRetry(any(), any());
        verify(leaseMetrics).recordLeaseEvent(
            PushWorkerLeaseMetricsPort.WorkerKind.EVALUATOR_RERUN,
            PushWorkerLeaseMetricsPort.LeaseEvent.RETRY_EXHAUSTED
        );
    }

    @Test
    void lostLeaseNeverCompletesOrRetriesStaleTarget() {
        PushEvaluatorRerunPort operations = mock(PushEvaluatorRerunPort.class);
        PushEvaluatorRerunProcessor processor = mock(PushEvaluatorRerunProcessor.class);
        ClaimedTarget target = target(1);
        PushEvaluatorRerunWorker worker = worker(
            operations, processor, mock(PushWorkerLeaseMetricsPort.class), 3
        );
        when(operations.expireDueTargets(NOW, 100)).thenReturn(Mono.just(0));
        when(operations.claimNext(any(), any(), any()))
            .thenReturn(Mono.just(target));
        when(operations.renewLease(target, NOW, LEASE)).thenReturn(Mono.just(false));
        when(processor.process(target)).thenReturn(Mono.never());
        when(operations.queueSnapshot()).thenReturn(Mono.empty());

        StepVerifier.withVirtualTime(worker::processNext)
            .thenAwait(Duration.ofSeconds(8))
            .expectNext(false)
            .verifyComplete();

        verify(operations, never()).complete(any(), any());
        verify(operations, never()).scheduleRetry(any(), any());
        verify(operations, never()).fail(any(), any(), any());
    }

    private static PushEvaluatorRerunWorker worker(
        PushEvaluatorRerunPort operations,
        PushEvaluatorRerunProcessor processor,
        PushWorkerLeaseMetricsPort metrics,
        int maxAttempts
    ) {
        return new PushEvaluatorRerunWorker(
            operations,
            processor,
            new PushEvaluationWorkerProperties(
                true,
                LEASE,
                maxAttempts,
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                2
            ),
            Clock.fixed(NOW, ZoneOffset.UTC),
            "worker-test",
            new PushQualitySafeTelemetry(ObservationRegistry.NOOP),
            metrics
        );
    }

    private static ClaimedTarget target(int attempt) {
        return new ClaimedTarget(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            "artifact:immutable-content",
            "a".repeat(64),
            4,
            "CHECK_CLARITY",
            UUID.randomUUID(),
            2,
            "b".repeat(64),
            UUID.randomUUID(),
            "c".repeat(64),
            NOW.plus(Duration.ofDays(1)),
            attempt,
            "worker-test",
            UUID.randomUUID(),
            NOW.plus(LEASE)
        );
    }

    private static EvaluatorResultEnvelope envelope() {
        return new EvaluatorResultEnvelope(
            "CHECK_CLARITY",
            UUID.nameUUIDFromBytes("CHECK_CLARITY".getBytes(
                java.nio.charset.StandardCharsets.UTF_8
            )),
            2,
            "b".repeat(64),
            "CONTENT_QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            EvaluatorResultStatus.COMPLETED,
            true,
            EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
            "COMPLIANT",
            "RULE_COMPLIANT",
            null,
            null,
            null,
            "ADVISORY",
            null,
            null,
            List.of(),
            null,
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            null,
            null,
            null,
            null
        );
    }
}
