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
import java.util.List;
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
    void retriesCorrectableRuntimeSchemaAndValidatorFailuresTwice() {
        PushSemanticRetryPolicy policy = new PushSemanticRetryPolicy();
        PushSemanticStageAttempt initial = attempt(1).start(NOW);

        var firstSchema = policy.decide(
                initial,
                FailureReason.SCHEMA_OUTPUT_INVALID,
                false
        );
        var secondSchema = policy.decide(
                attempt(2).start(NOW),
                FailureReason.SCHEMA_OUTPUT_INVALID,
                false
        );
        var thirdSchema = policy.decide(
                attempt(3).start(NOW),
                FailureReason.SCHEMA_OUTPUT_INVALID,
                false
        );
        var inventedEvidence = policy.decide(
                initial,
                FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
                false
        );
        var referenceOwnership = policy.decide(
                initial,
                FailureReason.REFERENCE_OWNERSHIP_VIOLATION,
                false
        );
        var repeatedInventedEvidence = policy.decide(
                attempt(2).start(NOW),
                FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
                false
        );
        var exhaustedInventedEvidence = policy.decide(
                attempt(3).start(NOW),
                FailureReason.INVENTED_EVIDENCE_OR_LITERAL,
                false
        );

        assertThat(firstSchema.retry()).isTrue();
        assertThat(firstSchema.nextAttemptNumber()).isEqualTo(2);
        assertThat(firstSchema.backoff()).isBetween(
                Duration.ofMillis(250),
                Duration.ofMillis(350)
        );
        assertThat(secondSchema.retry()).isTrue();
        assertThat(secondSchema.nextAttemptNumber()).isEqualTo(3);
        assertThat(secondSchema.failedAttemptStatus())
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);
        assertThat(thirdSchema.retry()).isFalse();
        assertThat(thirdSchema.failedAttemptStatus())
                .isEqualTo(AttemptStatus.INVALID_OUTPUT);
        assertThat(inventedEvidence.retry()).isTrue();
        assertThat(inventedEvidence.nextAttemptNumber()).isEqualTo(2);
        assertThat(inventedEvidence.failedAttemptStatus())
                .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);
        assertThat(referenceOwnership.retry()).isTrue();
        assertThat(referenceOwnership.nextAttemptNumber()).isEqualTo(2);
        assertThat(repeatedInventedEvidence.retry()).isTrue();
        assertThat(repeatedInventedEvidence.nextAttemptNumber()).isEqualTo(3);
        assertThat(repeatedInventedEvidence.failedAttemptStatus())
                .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);
        assertThat(exhaustedInventedEvidence.retry()).isFalse();
        assertThat(exhaustedInventedEvidence.failedAttemptStatus())
                .isEqualTo(AttemptStatus.REJECTED_BY_VALIDATOR);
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
                        com.svedentsov.qa.pushquality.infrastructure
                                .PushQualityOperationalMetrics.noop()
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
                .isEqualTo(AttemptStatus.RETRYABLE_FAILURE);
        assertThat(recovered.failureReason())
                .isEqualTo(FailureReason.UNKNOWN_RUNTIME_FAILURE);
        assertThat(recovered.completedAt()).isEqualTo(NOW.plusMillis(60));
        assertThat(port.value.get()).isEqualTo(recovered);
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
                        com.svedentsov.qa.pushquality.infrastructure
                                .PushQualityOperationalMetrics.noop()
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
                com.svedentsov.qa.pushquality.infrastructure
                        .PushQualityOperationalMetrics.noop()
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
                "content-only-v1"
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
