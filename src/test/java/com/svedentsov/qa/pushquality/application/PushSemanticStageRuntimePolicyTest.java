package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker
        .CircuitKey;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker
        .CircuitState;
import com.svedentsov.qa.pushquality.application.PushSemanticCircuitBreaker
        .PermitOutcome;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .FailureReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticStageRuntimePolicyTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T00:00:00Z");

    @Test
    void attemptSnapshotsAreImmutableAndAllowOnlyCanonicalTransitions() {
        PushSemanticStageAttempt queued = attempt(1);
        PushSemanticStageAttempt running = queued.start(
                NOW.plusMillis(10)
        );
        PushSemanticStageAttempt completed = running.complete(
                AttemptStatus.COMPLETED,
                hash(9),
                null,
                100,
                20,
                NOW.plusMillis(60)
        );

        assertThat(queued.status()).isEqualTo(AttemptStatus.QUEUED);
        assertThat(running.status()).isEqualTo(AttemptStatus.RUNNING);
        assertThat(completed.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(completed.latencyMillis()).isEqualTo(50);
        assertThatThrownBy(() -> completed.start(NOW.plusSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> attempt(4))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("initial plus two retries");
        assertThat(Arrays.stream(
                PushSemanticStageAttempt.class.getRecordComponents()
        ).map(component -> component.getName().toLowerCase()))
                .noneMatch(name -> name.contains("reasoning")
                        || name.contains("thinking")
                        || name.contains("chainofthought")
                        || name.contains("rawoutput")
                        || name.contains("prompttext")
                        || name.contains("messages"));
    }

    @Test
    void outputContractFailuresRetryTwiceAndGroundingOnce() {
        PushSemanticRetryPolicy policy = new PushSemanticRetryPolicy();
        PushSemanticStageAttempt initial = attempt(1).start(NOW);

        for (FailureReason reason : List.of(
            FailureReason.SCHEMA_OUTPUT_INVALID,
            FailureReason.MISSING_RESULT
        )) {
            var first = policy.decide(initial, reason, false);
            assertThat(first.retry()).as(reason.name()).isTrue();
            assertThat(first.nextAttemptNumber())
                .as(reason.name())
                .isEqualTo(2);
            assertThat(first.failedAttemptStatus())
                .as(reason.name())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

            var second = policy.decide(
                attempt(
                    PushSemanticRetryPolicy
                        .MAX_OUTPUT_CONTRACT_ATTEMPTS
                ).start(NOW),
                reason,
                false
            );
            assertThat(second.retry()).as(reason.name()).isFalse();
            assertThat(second.nextAttemptNumber())
                .as(reason.name())
                .isNull();
            assertThat(second.failedAttemptStatus())
                .as(reason.name())
                .isEqualTo(AttemptStatus.INVALID_OUTPUT);
        }
        var groundingFirst = policy.decide(
            initial,
            FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
            false
        );
        assertThat(groundingFirst.retry()).isTrue();
        assertThat(groundingFirst.nextAttemptNumber()).isEqualTo(2);
        assertThat(groundingFirst.failedAttemptStatus())
            .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var groundingSecond = policy.decide(
            attempt(2).start(NOW),
            FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
            false
        );
        assertThat(groundingSecond.retry()).isTrue();
        assertThat(groundingSecond.nextAttemptNumber()).isEqualTo(3);
        assertThat(groundingSecond.failedAttemptStatus())
            .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);

        var groundingThird = policy.decide(
            attempt(PushSemanticRetryPolicy.MAX_GROUNDING_REPAIR_ATTEMPTS)
                .start(NOW),
            FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
            false
        );
        assertThat(groundingThird.retry()).isFalse();
        assertThat(groundingThird.nextAttemptNumber()).isNull();
        assertThat(groundingThird.failedAttemptStatus())
            .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);

        var ownership = policy.decide(
            initial,
            FailureReason.REFERENCE_OWNERSHIP_VIOLATION,
            false
        );
        assertThat(ownership.retry()).isFalse();
        assertThat(ownership.nextAttemptNumber()).isNull();
        assertThat(ownership.failedAttemptStatus())
            .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);

        var transport = policy.decide(
            initial,
            FailureReason.TRANSPORT_UNAVAILABLE,
            false
        );
        assertThat(transport.retry()).isTrue();
        assertThat(transport.nextAttemptNumber()).isEqualTo(2);
        assertThat(transport.backoff()).isBetween(
                Duration.ofMillis(250),
                Duration.ofMillis(350)
        );
        for (FailureReason reason : List.of(
            FailureReason.TIMEOUT,
            FailureReason.TRUNCATED_OUTPUT
        )) {
            assertThat(policy.decide(initial, reason, false).retry())
                .as(reason.name())
                .isTrue();
        }

        Set<FailureReason> retryableFailures = EnumSet.of(
            FailureReason.TRANSPORT_UNAVAILABLE,
            FailureReason.TIMEOUT,
            FailureReason.OUT_OF_MEMORY,
            FailureReason.CONTEXT_OVERFLOW,
            FailureReason.TRUNCATED_OUTPUT,
            FailureReason.SCHEMA_OUTPUT_INVALID,
            FailureReason.MISSING_RESULT,
            FailureReason.INVENTED_EVIDENCE_OR_LITERAL
        );
        for (FailureReason reason : FailureReason.values()) {
            assertThat(PushSemanticRetryPolicy.mayRetry(reason))
                .as(reason.name())
                .isEqualTo(retryableFailures.contains(reason));
        }
        var unknown = policy.decide(
            initial,
            FailureReason.UNKNOWN_RUNTIME_FAILURE,
            false
        );
        assertThat(unknown.retry()).isFalse();
        assertThat(unknown.nextAttemptNumber()).isNull();
        assertThat(unknown.failedAttemptStatus())
            .isEqualTo(AttemptStatus.FAILED);

        PushSemanticStageAttempt interrupted = initial.complete(
            AttemptStatus.RETRYABLE_FAILURE,
            null,
            FailureReason.UNKNOWN_RUNTIME_FAILURE,
            0,
            0,
            NOW.plusMillis(50)
        );
        PushSemanticStageAttempt ordinaryUnknown = initial.complete(
            AttemptStatus.FAILED,
            null,
            FailureReason.UNKNOWN_RUNTIME_FAILURE,
            0,
            0,
            NOW.plusMillis(50)
        );
        assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(
            interrupted
        )).isFalse();
        assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(
            ordinaryUnknown
        )).isFalse();

        PushSemanticStageAttempt retryableSchema = initial.complete(
            AttemptStatus.RETRYABLE_FAILURE,
            null,
            FailureReason.SCHEMA_OUTPUT_INVALID,
            10,
            4,
            NOW.plusMillis(50)
        );
        PushSemanticStageAttempt exhaustedSchema = attempt(
            PushSemanticRetryPolicy.MAX_OUTPUT_CONTRACT_ATTEMPTS
        )
            .start(NOW)
            .complete(
                AttemptStatus.RETRYABLE_FAILURE,
                null,
                FailureReason.SCHEMA_OUTPUT_INVALID,
                10,
                4,
                NOW.plusMillis(50)
            );
        assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(
            retryableSchema
        )).isTrue();
        assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(
            exhaustedSchema
        )).isFalse();
    }

    @Test
    void halvesContentMicroBatchOnlyOnceForOomOrContextOverflow() {
        PushSemanticRetryPolicy policy = new PushSemanticRetryPolicy();
        ContentTaskInput input = new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(
                        item(1),
                        item(2),
                        item(3),
                        item(4)
                )
        );
        var decision = policy.decide(
                attempt(1).start(NOW),
                FailureReason.CONTEXT_OVERFLOW,
                false
        );

        List<ContentTaskInput> split = policy.splitOnce(input, decision);

        assertThat(split).hasSize(2);
        assertThat(split).allSatisfy(part ->
                assertThat(part.items()).hasSize(2)
        );
        assertThat(policy.decide(
                attempt(1).start(NOW),
                FailureReason.CONTEXT_OVERFLOW,
                true
        ).splitMicroBatch()).isFalse();
    }

    @Test
    void circuitOpensAfterFiveFailuresAndAllowsOneHalfOpenProbe() {
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        CircuitKey key = new CircuitKey(hash(1), hash(2));

        for (int index = 0; index < 5; index++) {
            var permit = breaker.acquire(
                    key,
                    new UUID(0L, index + 1L),
                    NOW.plusSeconds(index)
            ).permit();
            breaker.recordRuntimeFailure(
                    permit,
                    NOW.plusSeconds(index)
            );
        }

        assertThat(breaker.snapshot(key).state())
                .isEqualTo(CircuitState.OPEN);
        assertThat(breaker.acquire(
                key,
                new UUID(0L, 10L),
                NOW.plusSeconds(30)
        ).permitted()).isFalse();

        Instant halfOpenAt = NOW.plus(
                PushSemanticCircuitBreaker.OPEN_DURATION
        ).plusSeconds(5);
        var probe = breaker.acquire(
                key,
                new UUID(0L, 11L),
                halfOpenAt
        );
        assertThat(probe.permitted()).isTrue();
        assertThat(probe.snapshot().state())
                .isEqualTo(CircuitState.HALF_OPEN);
        assertThat(breaker.acquire(
                key,
                new UUID(0L, 12L),
                halfOpenAt
        ).permitted()).isFalse();

        breaker.recordSuccess(probe.permit(), halfOpenAt);
        assertThat(breaker.snapshot(key).state())
                .isEqualTo(CircuitState.CLOSED);
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test
    void circuitPermitCompletionIsTerminalAndIdempotent() {
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        CircuitKey key = new CircuitKey(hash(1), hash(2));
        UUID attemptId = new UUID(0L, 20L);
        var permit = breaker.acquire(
                key,
                attemptId,
                NOW
        ).permit();
        var activeReplay = breaker.acquire(key, attemptId, NOW);

        var completed = breaker.recordSuccess(permit, NOW.plusMillis(1));
        var cleanupReplay = breaker.abandon(permit, NOW.plusMillis(2));

        assertThat(activeReplay.permitted()).isFalse();
        assertThat(activeReplay.replay()).isTrue();
        assertThat(activeReplay.permit()).isNull();
        assertThat(completed.replay()).isFalse();
        assertThat(completed.outcome()).isEqualTo(PermitOutcome.SUCCESS);
        assertThat(cleanupReplay.replay()).isTrue();
        assertThat(cleanupReplay.outcome()).isEqualTo(PermitOutcome.SUCCESS);
        assertThat(breaker.activePermitCount()).isZero();
        assertThat(breaker.activePermitCount(key)).isZero();
    }

    @Test
    void circuitOrphanSweepProcessesNoMoreThanItsBoundedLimit() {
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        CircuitKey key = new CircuitKey(hash(1), hash(2));
        breaker.acquire(key, new UUID(0L, 30L), NOW);
        breaker.acquire(key, new UUID(0L, 31L), NOW);
        Instant expiresAt = NOW.plus(
                PushSemanticCircuitBreaker.PERMIT_TTL
        );

        var first = breaker.abandonExpired(expiresAt, 1);

        assertThat(first.inspected()).isEqualTo(1);
        assertThat(first.abandoned()).isEqualTo(1);
        assertThat(first.remainingActive()).isEqualTo(1);
        assertThat(breaker.snapshot(key).activePermits()).isEqualTo(1);

        var second = breaker.abandonExpired(expiresAt, 1);
        assertThat(second.abandoned()).isEqualTo(1);
        assertThat(second.remainingActive()).isZero();
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test
    void expiredHalfOpenPermitIsAbandonedAndOnlyOneProbeIsReadmitted()
            throws Exception {
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        CircuitKey key = new CircuitKey(hash(1), hash(2));
        for (int index = 0; index < 5; index++) {
            Instant failureAt = NOW.plusSeconds(index);
            var permit = breaker.acquire(
                    key,
                    new UUID(1L, index + 1L),
                    failureAt
            ).permit();
            breaker.recordRuntimeFailure(permit, failureAt);
        }
        Instant halfOpenAt = NOW.plus(
                PushSemanticCircuitBreaker.OPEN_DURATION
        ).plusSeconds(5);
        var orphan = breaker.acquire(
                key,
                new UUID(1L, 10L),
                halfOpenAt
        );

        assertThat(orphan.permitted()).isTrue();
        assertThat(breaker.acquire(
                key,
                new UUID(1L, 11L),
                halfOpenAt
        ).permitted()).isFalse();

        var swept = breaker.abandonExpired(
                orphan.permit().expiresAt(),
                1
        );
        assertThat(swept.abandoned()).isEqualTo(1);
        assertThat(swept.remainingActive()).isZero();
        assertThat(breaker.snapshot(key).halfOpenProbeInFlight()).isFalse();

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PushSemanticCircuitBreaker.PermitDecision>> futures =
                new ArrayList<>();
        try {
            for (int index = 0; index < 8; index++) {
                int probeIndex = index;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return breaker.acquire(
                            key,
                            new UUID(1L, 12L + probeIndex),
                            orphan.permit().expiresAt()
                    );
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<PushSemanticCircuitBreaker.PermitDecision> decisions =
                    new ArrayList<>();
            for (var future : futures) {
                decisions.add(future.get(5, TimeUnit.SECONDS));
            }
            assertThat(decisions).filteredOn(decision ->
                    decision.permitted()).hasSize(1);
            assertThat(decisions).filteredOn(decision ->
                    !decision.permitted()).hasSize(7);
            var nextProbe = decisions.stream()
                    .filter(decision -> decision.permitted())
                    .findFirst()
                    .orElseThrow();
            breaker.abandon(
                    nextProbe.permit(),
                    orphan.permit().expiresAt()
            );
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test
    void coordinatorPersistsAttemptsAndReturnsBoundedRetryDecision() {
        InMemoryAttemptPort port = new InMemoryAttemptPort();
        SemanticBudgetLedgerPort budgets = acceptingBudget();
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        PushSemanticStageRuntimeCoordinator coordinator =
                new PushSemanticStageRuntimeCoordinator(
                        port,
                        budgets,
                        new PushSemanticRetryPolicy(),
                        breaker,
                        PushQualityPortTestDoubles.metrics()
                );
        CircuitKey key = new CircuitKey(hash(7), hash(8));
        PushSemanticStageAttempt queued = attempt(1);

        var started = coordinator.queueAndStart(
                queued,
                new SemanticBudgetLedgerPort.ReservationCommand(
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000004"
                        ),
                        UUID.fromString(
                                "50000000-0000-0000-0000-000000000005"
                        ),
                        queued.rowEvaluationId(),
                        queued.semanticBatchId(),
                        queued.semanticExecutionId(),
                        queued.attemptId(),
                        queued.taskType(),
                        100,
                        20
                ),
                key,
                NOW.plusMillis(10)
        ).block();
        var failed = coordinator.completeFailure(
                started.startedAttempt(),
                FailureReason.TIMEOUT,
                100,
                0,
                false,
                NOW.plusMillis(50)
        ).block();

        assertThat(started.disposition()).isEqualTo(
                PushSemanticStageRuntimeCoordinator.StartDisposition
                        .STARTED
        );
        assertThat(failed.terminalAttempt().status())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);
        assertThat(failed.retryDecision().retry()).isTrue();
        assertThat(failed.retryDecision().nextAttemptNumber())
                .isEqualTo(2);
        assertThat(port.value.get()).isEqualTo(
                failed.terminalAttempt()
        );
        assertThat(breaker.activePermitCount()).isZero();
    }

    @Test
    void invalidModelOutputDoesNotOpenProviderCircuit() {
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        CircuitKey key = new CircuitKey(hash(7), hash(8));

        for (int index = 0;
             index < PushSemanticCircuitBreaker.FAILURE_THRESHOLD;
             index++) {
            InMemoryAttemptPort port = new InMemoryAttemptPort();
            PushSemanticStageRuntimeCoordinator coordinator = coordinator(
                    port,
                    breaker
            );
            PushSemanticStageAttempt queued = attemptForCircuit(index);
            var started = coordinator.queueAndStart(
                    queued,
                    reservation(queued),
                    key,
                    NOW.plusSeconds(index)
            ).block();

            assertThat(started).isNotNull();
            assertThat(started.disposition()).isEqualTo(
                    PushSemanticStageRuntimeCoordinator.StartDisposition
                            .STARTED
            );
            coordinator.completeFailure(
                    started.startedAttempt(),
                    FailureReason.SCHEMA_OUTPUT_INVALID,
                    100,
                    20,
                    false,
                    NOW.plusSeconds(index).plusMillis(50)
            ).block();
        }

        assertThat(breaker.snapshot(key).state())
                .isEqualTo(CircuitState.CLOSED);
        assertThat(breaker.snapshot(key).consecutiveFailuresInWindow())
                .isZero();
        assertThat(breaker.acquire(
                key,
                new UUID(0L, 99L),
                NOW.plusSeconds(30)
        ).permitted()).isTrue();
    }

    @Test
    void coordinatorTerminalizesInterruptedAttemptWithoutLostPermit() {
        InMemoryAttemptPort port = new InMemoryAttemptPort();
        PushSemanticStageRuntimeCoordinator coordinator = coordinator(
                port,
                new PushSemanticCircuitBreaker()
        );
        PushSemanticStageAttempt running = attempt(1).start(
                NOW.plusMillis(10)
        );
        port.value.set(running);

        PushSemanticStageAttempt recovered = coordinator.recoverInterrupted(
                running,
                NOW.plusMillis(60)
        ).block();

        assertThat(recovered).isNotNull();
        assertThat(recovered.status())
                .isEqualTo(AttemptStatus.FAILED);
        assertThat(recovered.failureReason())
                .isEqualTo(FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(recovered.completedAt()).isEqualTo(NOW.plusMillis(60));
        assertThat(port.value.get()).isEqualTo(recovered);
        assertThat(coordinator.recoverInterrupted(recovered, 99, 88, NOW.plusSeconds(1)).block())
            .isEqualTo(recovered);
        assertThat(coordinator.recoverInterrupted(running, NOW.plusSeconds(2)).block()).isEqualTo(recovered);
        assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(recovered)).isFalse();
    }

    @Test
    void safetyCorrectionRejectsEveryLegacyUnknownAttemptUnderCurrentPolicy() {
        assertThat(PushSemanticRetryPolicy.VERSION).isEqualTo("semantic-retry-v14");
        for (int number = 1; number <= PushSemanticRetryPolicy.MAX_ATTEMPTS; number++) {
            for (var status : List.of(AttemptStatus.FAILED, AttemptStatus.RETRYABLE_FAILURE)) {
                var previous = attempt(number).start(NOW).complete(status, null, FailureReason.UNKNOWN_RUNTIME_FAILURE,
                    12, 7, NOW.plusMillis(50));
                assertThat(PushSemanticRetryPolicy.mayResumeDurableAttempt(previous)).isFalse();
                InMemoryAttemptPort port = new InMemoryAttemptPort();
                port.value.set(previous);
                assertThat(coordinator(port, new PushSemanticCircuitBreaker())
                    .recoverInterrupted(previous, 0, 0, NOW.plusSeconds(1)).block()).isEqualTo(previous);
                assertThat(port.value.get().inputTokens()).isEqualTo(12);
                assertThat(port.value.get().outputTokens()).isEqualTo(7);
            }
        }
    }

    @Test
    void interruptedRecoveryDoesNotReclassifyKnownTerminalOutcomesOrLoseUsage() {
        var running = attempt(1).start(NOW);
        var outcomes = List.of(
            running.complete(AttemptStatus.COMPLETED, hash(9), null, 12, 7, NOW.plusMillis(10)),
            running.complete(AttemptStatus.ABSTAINED, hash(9), FailureReason.MODEL_ABSTAINED, 12, 7, NOW.plusMillis(10)),
            running.complete(AttemptStatus.RETRYABLE_FAILURE, null, FailureReason.TIMEOUT, 12, 7, NOW.plusMillis(10)),
            running.complete(AttemptStatus.REJECTED_BY_VALIDATOR, null, FailureReason.SECURITY_VIOLATION, 12, 7, NOW.plusMillis(10)));
        for (var stored : outcomes) {
            InMemoryAttemptPort port = new InMemoryAttemptPort();
            port.value.set(stored);
            assertThat(coordinator(port, new PushSemanticCircuitBreaker())
                .recoverInterrupted(running, 0, 0, NOW.plusSeconds(1)).block()).isEqualTo(stored);
            assertThat(port.value.get()).isEqualTo(stored);
        }
    }

    @Test
    void coordinatorRepairsCompletedAttemptFromDurableReplay() {
        InMemoryAttemptPort port = new InMemoryAttemptPort();
        PushSemanticStageRuntimeCoordinator coordinator = coordinator(
                port,
                new PushSemanticCircuitBreaker()
        );
        PushSemanticStageAttempt running = attempt(1).start(
                NOW.plusMillis(10)
        );
        port.value.set(running);

        PushSemanticStageAttempt recovered = coordinator.recoverCompleted(
                running,
                hash(9),
                NOW.plusMillis(60)
        ).block();

        assertThat(recovered).isNotNull();
        assertThat(recovered.status()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(recovered.outputFingerprint()).isEqualTo(hash(9));
        assertThat(recovered.failureReason()).isNull();
        assertThat(recovered.completedAt()).isEqualTo(NOW.plusMillis(60));
        assertThat(port.value.get()).isEqualTo(recovered);
    }

    @Test
    void completedRecoveryReplaysExactOutcomeWithoutChangingTimestampOrUsage() {
        var port = new InMemoryAttemptPort();
        var coordinator = coordinator(port, new PushSemanticCircuitBreaker());
        var running = attempt(1).start(NOW.plusMillis(10));
        port.value.set(running);
        var completed = coordinator.recoverCompleted(running, hash(9), 12, 7, NOW.plusMillis(60)).block();

        assertThat(coordinator.recoverCompleted(running, hash(9), 12, 7, NOW.plusSeconds(2)).block())
            .isEqualTo(completed);
        assertThat(coordinator.recoverCompleted(completed, hash(9), 12, 7, NOW.plusSeconds(3)).block())
            .isEqualTo(completed);
        assertThat(port.value.get()).isEqualTo(completed);
    }

    @Test
    void completedRecoveryRejectsConflictingOutputUsageAndKnownTerminalOutcomes() {
        var port = new InMemoryAttemptPort();
        var coordinator = coordinator(port, new PushSemanticCircuitBreaker());
        var running = attempt(1).start(NOW.plusMillis(10));
        var completed = running.complete(AttemptStatus.COMPLETED, hash(9), null, 12, 7, NOW.plusMillis(60));
        port.value.set(completed);
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(8), 12, 7, NOW.plusSeconds(2)).block())
            .hasMessageContaining("outcome mismatch");
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), 13, 7, NOW.plusSeconds(2)).block())
            .hasMessageContaining("outcome mismatch");
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), 12, 8, NOW.plusSeconds(2)).block())
            .hasMessageContaining("outcome mismatch");
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), NOW.plusSeconds(2)).block())
            .hasMessageContaining("outcome mismatch");
        assertThat(port.value.get()).isEqualTo(completed);
        var failed = running.complete(AttemptStatus.FAILED, null, FailureReason.UNKNOWN_RUNTIME_FAILURE,
            12, 7, NOW.plusMillis(60));
        port.value.set(failed);
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), 12, 7, NOW.plusSeconds(2)).block())
            .hasMessageContaining("outcome mismatch");
        assertThat(port.value.get()).isEqualTo(failed);
    }

    @Test
    void completedRecoveryRejectsMissingOrMismatchedImmutableIdentity() {
        var port = new InMemoryAttemptPort();
        var coordinator = coordinator(port, new PushSemanticCircuitBreaker());
        var running = attempt(1).start(NOW.plusMillis(10));
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), NOW.plusSeconds(2)).block())
            .hasMessageContaining("identity mismatch");
        var other = new PushSemanticStageAttempt(running.attemptId(), running.semanticBatchId(),
            running.semanticExecutionId(), running.rowEvaluationId(), running.taskType(), running.candidateRef(),
            running.evaluatorVersionId(), running.attemptNumber(), running.status(), hash(99),
            running.promptVersion(), running.rubricVersion(), running.outputSchemaVersion(), running.inputFingerprint(),
            running.outputFingerprint(), running.failureReason(), running.inputTokens(), running.outputTokens(),
            running.latencyMillis(), running.startedAt(), running.completedAt());
        port.value.set(other);
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), NOW.plusSeconds(2)).block())
            .hasMessageContaining("identity mismatch");
        assertThat(port.value.get()).isEqualTo(other);
    }

    @Test
    void completedRecoveryPropagatesWriteFailureWithoutInventingCompletion() {
        var port = new InMemoryAttemptPort(false, true);
        var coordinator = coordinator(port, new PushSemanticCircuitBreaker());
        var running = attempt(1).start(NOW.plusMillis(10));
        port.value.set(running);
        assertThatThrownBy(() -> coordinator.recoverCompleted(running, hash(9), NOW.plusSeconds(2)).block())
            .hasMessageContaining("terminal write failed");
        assertThat(port.value.get()).isEqualTo(running);
    }

    @Test
    void coordinatorTerminalizesRejectedDurableReservation() {
        InMemoryAttemptPort port = new InMemoryAttemptPort();
        PushSemanticStageRuntimeCoordinator coordinator =
                new PushSemanticStageRuntimeCoordinator(
                        port,
                        rejectingBudget(
                                SemanticBudgetLedgerPort.BudgetRejection
                                        .ROW_TOKEN_BUDGET_EXHAUSTED
                        ),
                        new PushSemanticRetryPolicy(),
                        new PushSemanticCircuitBreaker(),
                        PushQualityPortTestDoubles.metrics()
                );
        PushSemanticStageAttempt queued = attempt(1);

        var decision = coordinator.queueAndStart(
                queued,
                new SemanticBudgetLedgerPort.ReservationCommand(
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000004"
                        ),
                        UUID.fromString(
                                "50000000-0000-0000-0000-000000000005"
                        ),
                        queued.rowEvaluationId(),
                        queued.semanticBatchId(),
                        queued.semanticExecutionId(),
                        queued.attemptId(),
                        queued.taskType(),
                        100,
                        20
                ),
                new CircuitKey(hash(7), hash(8)),
                NOW.plusMillis(10)
        ).block();

        assertThat(decision).isNotNull();
        assertThat(decision.disposition()).isEqualTo(
                PushSemanticStageRuntimeCoordinator.StartDisposition
                        .UNAVAILABLE
        );
        assertThat(decision.startedAttempt()).isNull();
        assertThat(decision.terminalOrReplay().status())
                .isEqualTo(AttemptStatus.FAILED);
        assertThat(decision.terminalOrReplay().failureReason())
                .isEqualTo(FailureReason.BUDGET_EXHAUSTED);
        assertThat(port.value.get()).isEqualTo(
                decision.terminalOrReplay()
        );
    }

    @Test
    void coordinatorPersistsTypedProjectBudgetRejection() {
        for (var rejection : List.of(
                SemanticBudgetLedgerPort.BudgetRejection.PROJECT_CALL_BUDGET_EXHAUSTED,
                SemanticBudgetLedgerPort.BudgetRejection.PROJECT_TOKEN_BUDGET_EXHAUSTED
        )) {
            InMemoryAttemptPort port = new InMemoryAttemptPort();
            PushSemanticStageRuntimeCoordinator coordinator =
                    new PushSemanticStageRuntimeCoordinator(
                            port,
                            rejectingBudget(rejection),
                            new PushSemanticRetryPolicy(),
                            new PushSemanticCircuitBreaker(),
                            PushQualityPortTestDoubles.metrics()
                    );
            PushSemanticStageAttempt queued = attempt(1);
            var decision = coordinator.queueAndStart(
                    queued,
                    reservation(queued),
                    new CircuitKey(hash(7), hash(8)),
                    NOW.plusMillis(10)
            ).block();

            assertThat(decision).isNotNull();
            assertThat(decision.disposition()).isEqualTo(
                    PushSemanticStageRuntimeCoordinator.StartDisposition.UNAVAILABLE
            );
            assertThat(decision.terminalOrReplay().failureReason().name())
                    .isEqualTo(rejection.name());
            assertThat(port.value.get().failureReason().name())
                    .isEqualTo(rejection.name());
        }
    }

    @Test
    void startAdmissionUsesTheSameCallThenTokenOrderAsTheLedger() {
        var limits = new PushProjectSemanticBudgetPort.Limits(10, 100, 0, 0);
        var policy = new PushProjectSemanticBudgetPort.Policy(1, limits, NOW);
        var callExhausted = new PushProjectSemanticBudgetPort.Snapshot(
                PushProjectSemanticBudgetPort.Snapshot.VERSION,
                UUID.randomUUID(),
                NOW,
                NOW.plusSeconds(60),
                NOW,
                policy,
                new PushProjectSemanticBudgetPort.Counters(10, 0, 0, 0, 0, 0),
                new PushProjectSemanticBudgetPort.Counters(0, 0, 0, 0, 0, 0),
                List.of()
        );
        assertThat(callExhausted.startAdmission().rejection())
                .isEqualTo(PushProjectSemanticBudgetPort.StartRejection.PROJECT_CALL_BUDGET_EXHAUSTED);

        var tokenExhausted = new PushProjectSemanticBudgetPort.Snapshot(
                PushProjectSemanticBudgetPort.Snapshot.VERSION,
                UUID.randomUUID(),
                NOW,
                NOW.plusSeconds(60),
                NOW,
                policy,
                new PushProjectSemanticBudgetPort.Counters(1, 0, 0, 0, 0, 100),
                new PushProjectSemanticBudgetPort.Counters(0, 0, 0, 0, 0, 0),
                List.of()
        );
        assertThat(tokenExhausted.startAdmission().rejection())
                .isEqualTo(PushProjectSemanticBudgetPort.StartRejection.PROJECT_TOKEN_BUDGET_EXHAUSTED);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void coordinatorTerminalizesReservationErrorBeforePropagatingItWithoutUsageOrPermit(boolean synchronous) {
        var port = new InMemoryAttemptPort();
        var breaker = new PushSemanticCircuitBreaker();
        var budgets = org.mockito.Mockito.mock(SemanticBudgetLedgerPort.class);
        var failure = new IllegalStateException("semantic budget profile schema is unsupported");
        var queued = attempt(1);
        var command = reservation(queued);
        if (synchronous) {
            org.mockito.Mockito.when(budgets.reserve(command)).thenThrow(failure);
        } else {
            org.mockito.Mockito.when(budgets.reserve(command)).thenReturn(Mono.error(failure));
        }
        var coordinator = new PushSemanticStageRuntimeCoordinator(port, budgets,
            new PushSemanticRetryPolicy(), breaker, PushQualityPortTestDoubles.metrics());

        assertThatThrownBy(() -> coordinator.queueAndStart(queued, command,
            new CircuitKey(hash(7), hash(8)), NOW.plusMillis(10)).block()).isSameAs(failure);

        assertThat(port.value.get().status()).isEqualTo(AttemptStatus.FAILED);
        assertThat(port.value.get().failureReason()).isEqualTo(FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(port.value.get().inputTokens()).isZero();
        assertThat(port.value.get().outputTokens()).isZero();
        assertThat(port.value.get().outputFingerprint()).isNull();
        assertThat(breaker.activePermitCount()).isZero();
        org.mockito.Mockito.verify(budgets).reserve(command);
        org.mockito.Mockito.verifyNoMoreInteractions(budgets);
    }

    @Test
    void reservationErrorDoesNotPretendTerminalPersistenceSucceeded() {
        var port = new InMemoryAttemptPort(false, true);
        var breaker = new PushSemanticCircuitBreaker();
        var budgets = org.mockito.Mockito.mock(SemanticBudgetLedgerPort.class);
        var queued = attempt(1);
        var command = reservation(queued);
        org.mockito.Mockito.when(budgets.reserve(command))
            .thenReturn(Mono.error(new IllegalStateException("budget admission failed")));
        var coordinator = new PushSemanticStageRuntimeCoordinator(port, budgets,
            new PushSemanticRetryPolicy(), breaker, PushQualityPortTestDoubles.metrics());

        assertThatThrownBy(() -> coordinator.queueAndStart(queued, command,
            new CircuitKey(hash(7), hash(8)), NOW.plusMillis(10)).block())
            .hasMessageContaining("terminal write failed");
        assertThat(port.value.get().status()).isEqualTo(AttemptStatus.RUNNING);
        assertThat(breaker.activePermitCount()).isZero();
        org.mockito.Mockito.verify(budgets).reserve(command);
        org.mockito.Mockito.verifyNoMoreInteractions(budgets);
    }

    @Test
    void coordinatorDoesNotAcquirePermitWhenMarkRunningFails() {
        InMemoryAttemptPort port = new InMemoryAttemptPort(true, false);
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        PushSemanticStageRuntimeCoordinator coordinator =
                coordinator(port, breaker);
        PushSemanticStageAttempt queued = attempt(1);

        assertThatThrownBy(() -> coordinator.queueAndStart(
                queued,
                reservation(queued),
                new CircuitKey(hash(7), hash(8)),
                NOW.plusMillis(10)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mark running");

        assertThat(breaker.activePermitCount()).isZero();
        assertThat(port.value.get().status()).isEqualTo(AttemptStatus.QUEUED);
    }

    @Test
    void cancelledDiagnosticTerminalizesQueueWithoutPermitOrBudgetExhaustionMetric() {
        var port = new InMemoryAttemptPort();
        var breaker = new PushSemanticCircuitBreaker();
        var metrics = org.mockito.Mockito.mock(PushQualityMetricsPort.class);
        var coordinator = new PushSemanticStageRuntimeCoordinator(port,
            rejectingBudget(SemanticBudgetLedgerPort.BudgetRejection.EXECUTION_CANCELLED),
            new PushSemanticRetryPolicy(), breaker, metrics);
        var queued = attempt(1);
        var decision = coordinator.queueAndStart(queued,reservation(queued),new CircuitKey(hash(7),hash(8)),NOW.plusMillis(10)).block();
        assertThat(decision.disposition()).isEqualTo(PushSemanticStageRuntimeCoordinator.StartDisposition.UNAVAILABLE);
        assertThat(decision.terminalOrReplay().status()).isEqualTo(AttemptStatus.FAILED);
        assertThat(decision.terminalOrReplay().failureReason()).isEqualTo(FailureReason.CANCELLED);
        assertThat(port.value.get()).isEqualTo(decision.terminalOrReplay());
        assertThat(breaker.activePermitCount()).isZero();
        org.mockito.Mockito.verifyNoInteractions(metrics);
    }

    @Test
    void coordinatorAbandonsPermitWhenTerminalWriteFails() {
        InMemoryAttemptPort port = new InMemoryAttemptPort(false, true);
        PushSemanticCircuitBreaker breaker =
                new PushSemanticCircuitBreaker();
        PushSemanticStageRuntimeCoordinator coordinator =
                coordinator(port, breaker);
        PushSemanticStageAttempt queued = attempt(1);
        var started = coordinator.queueAndStart(
                queued,
                reservation(queued),
                new CircuitKey(hash(7), hash(8)),
                NOW.plusMillis(10)
        ).block();

        assertThat(started).isNotNull();
        assertThat(breaker.activePermitCount()).isEqualTo(1);
        assertThatThrownBy(() -> coordinator.completeSuccess(
                started.startedAttempt(),
                hash(9),
                100,
                20,
                NOW.plusMillis(50)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("terminal write");

        assertThat(breaker.activePermitCount()).isZero();
        var cleanupReplay = breaker.abandon(
                started.startedAttempt().circuitPermit(),
                NOW.plusMillis(60)
        );
        assertThat(cleanupReplay.replay()).isTrue();
        assertThat(cleanupReplay.outcome())
                .isEqualTo(PermitOutcome.ABANDONED);
    }

    private static PushSemanticStageRuntimeCoordinator coordinator(
            PushSemanticStageAttemptPort port,
            PushSemanticCircuitBreaker breaker
    ) {
        return new PushSemanticStageRuntimeCoordinator(
                port,
                acceptingBudget(),
                new PushSemanticRetryPolicy(),
                breaker,
                PushQualityPortTestDoubles.metrics()
        );
    }

    private static SemanticBudgetLedgerPort.ReservationCommand reservation(
            PushSemanticStageAttempt attempt
    ) {
        return new SemanticBudgetLedgerPort.ReservationCommand(
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000004"
                ),
                UUID.fromString(
                        "50000000-0000-0000-0000-000000000005"
                ),
                attempt.rowEvaluationId(),
                attempt.semanticBatchId(),
                attempt.semanticExecutionId(),
                attempt.attemptId(),
                attempt.taskType(),
                100,
                20
        );
    }

    private static PushSemanticStageAttempt attempt(int number) {
        return PushSemanticStageAttempt.queued(
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000002"
                ),
                UUID.fromString(
                        "30000000-0000-0000-0000-000000000003"
                ),
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                number,
                hash(4),
                versions(),
                hash(5),
                NOW
        );
    }

    private static PushSemanticStageAttempt attemptForCircuit(int index) {
        return PushSemanticStageAttempt.queued(
                new UUID(10L, index + 1L),
                new UUID(20L, index + 1L),
                new UUID(30L, index + 1L),
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                1,
                hash(4),
                versions(),
                hash(100 + index),
                NOW
        );
    }

    private static PushSemanticBatchVersions versions() {
        return new PushSemanticBatchVersions(
                "push-content-v1",
                "claim-extract-prompt-v1",
                hash(1),
                "claim-extract-rubric-v1",
                hash(2),
                "claim-extract-v1",
                hash(3),
                "gpt-oss-20b-local-v1",
                hash(4),
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                null
        );
    }

    private static SemanticContentItem item(int index) {
        return new SemanticContentItem(
                "item-" + index,
                hash(index),
                "title",
                "description",
                List.of()
        );
    }

    private static String hash(int value) {
        return "%064x".formatted(value);
    }

    private static SemanticBudgetLedgerPort acceptingBudget() {
        return new SemanticBudgetLedgerPort() {
            @Override
            public Mono<ReservationDecision> reserve(
                    ReservationCommand command
            ) {
                return Mono.just(new ReservationDecision(
                        true,
                        false,
                        null,
                        snapshotValue()
                ));
            }

            @Override
            public Mono<UsageWriteResult> recordUsage(
                    UsageTelemetry telemetry
            ) {
                return Mono.just(new UsageWriteResult(
                        telemetry.attemptId(),
                        telemetry.inputTokens(),
                        telemetry.outputTokens(),
                        false,
                        NOW
                ));
            }

            @Override
            public Mono<BudgetSnapshot> snapshot(
                    UUID projectId,
                    UUID runId,
                    UUID rowEvaluationId
            ) {
                return Mono.just(snapshotValue());
            }

            private BudgetSnapshot snapshotValue() {
                return new BudgetSnapshot(
                        NOW,
                        1,
                        0,
                        120,
                        0,
                        0,
                        0,
                        1,
                        120,
                        0,
                        0,
                        0,
                        0,
                        0
                );
            }
        };
    }

    private static SemanticBudgetLedgerPort rejectingBudget(
            SemanticBudgetLedgerPort.BudgetRejection rejection
    ) {
        return new SemanticBudgetLedgerPort() {
            @Override
            public Mono<ReservationDecision> reserve(
                    ReservationCommand command
            ) {
                return Mono.just(new ReservationDecision(
                        false,
                        false,
                        rejection,
                        snapshotValue()
                ));
            }

            @Override
            public Mono<UsageWriteResult> recordUsage(
                    UsageTelemetry telemetry
            ) {
                return Mono.error(new AssertionError(
                        "rejected reservation cannot record usage"
                ));
            }

            @Override
            public Mono<BudgetSnapshot> snapshot(
                    UUID projectId,
                    UUID runId,
                    UUID rowEvaluationId
            ) {
                return Mono.just(snapshotValue());
            }

            private BudgetSnapshot snapshotValue() {
                return new BudgetSnapshot(
                        NOW,
                        19,
                        0,
                        32_000,
                        0,
                        0,
                        0,
                        19,
                        32_000,
                        0,
                        0,
                        0,
                        0,
                        0
                );
            }
        };
    }

    private static final class InMemoryAttemptPort
            implements PushSemanticStageAttemptPort {

        private final AtomicReference<PushSemanticStageAttempt> value =
                new AtomicReference<>();
        private final boolean failMarkRunning;
        private final boolean failTerminalWrite;

        private InMemoryAttemptPort() {
            this(false, false);
        }

        private InMemoryAttemptPort(
                boolean failMarkRunning,
                boolean failTerminalWrite
        ) {
            this.failMarkRunning = failMarkRunning;
            this.failTerminalWrite = failTerminalWrite;
        }

        @Override
        public Mono<AttemptWriteResult> putQueuedIfAbsent(
                PushSemanticStageAttempt attempt
        ) {
            PushSemanticStageAttempt previous =
                    value.compareAndExchange(null, attempt);
            return Mono.just(new AttemptWriteResult(
                    previous == null ? attempt : previous,
                    previous != null
            ));
        }

        @Override
        public Mono<PushSemanticStageAttempt> markRunning(
                PushSemanticStageAttempt running
        ) {
            if (failMarkRunning) {
                return Mono.error(new IllegalStateException(
                        "mark running failed"
                ));
            }
            value.set(running);
            return Mono.just(running);
        }

        @Override
        public Mono<PushSemanticStageAttempt> finish(
                PushSemanticStageAttempt terminal
        ) {
            if (failTerminalWrite) {
                return Mono.error(new IllegalStateException(
                        "terminal write failed"
                ));
            }
            value.set(terminal);
            return Mono.just(terminal);
        }

        @Override
        public Mono<PushSemanticStageAttempt> find(UUID attemptId) {
            PushSemanticStageAttempt stored = value.get();
            return stored != null
                    && stored.attemptId().equals(attemptId)
                    ? Mono.just(stored)
                    : Mono.empty();
        }
    }
}
