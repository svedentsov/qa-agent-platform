package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt
        .FailureReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Bounded retry classifier: initial plus one fresh immutable attempt.
 */
@Component
public final class PushSemanticRetryPolicy {

    public static final String VERSION = "semantic-retry-v1";
    public static final int MAX_ATTEMPTS = 2;
    private static final Duration BASE_BACKOFF =
            Duration.ofMillis(250);
    private static final Duration MAX_JITTER =
            Duration.ofMillis(100);

    public RetryDecision decide(
            PushSemanticStageAttempt failedAttempt,
            FailureReason reason,
            boolean microBatchAlreadySplit
    ) {
        Objects.requireNonNull(failedAttempt, "failedAttempt");
        Objects.requireNonNull(reason, "reason");
        if (failedAttempt.status() != AttemptStatus.RUNNING) {
            throw new IllegalArgumentException(
                    "retry policy requires a running attempt"
            );
        }
        AttemptStatus terminalStatus = terminalStatus(
                reason,
                failedAttempt.attemptNumber()
        );
        boolean retry = retryable(reason)
                && failedAttempt.attemptNumber() < MAX_ATTEMPTS;
        boolean split = retry
                && !microBatchAlreadySplit
                && (reason == FailureReason.OUT_OF_MEMORY
                || reason == FailureReason.CONTEXT_OVERFLOW);
        Duration backoff = retry
                ? deterministicBackoff(failedAttempt)
                : Duration.ZERO;
        return new RetryDecision(
                terminalStatus,
                retry,
                retry ? failedAttempt.attemptNumber() + 1 : null,
                backoff,
                split
        );
    }

    public List<ContentTaskInput> splitOnce(
            SemanticTaskInput input,
            RetryDecision decision
    ) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(decision, "decision");
        if (!decision.splitMicroBatch()) {
            return List.of();
        }
        if (!(input instanceof ContentTaskInput content)
                || content.items().size() < 2) {
            return List.of();
        }
        int midpoint = content.items().size() / 2;
        return List.of(
                new ContentTaskInput(
                        content.taskType(),
                        content.items().subList(0, midpoint)
                ),
                new ContentTaskInput(
                        content.taskType(),
                        content.items().subList(
                                midpoint,
                                content.items().size()
                        )
                )
        );
    }

    private static AttemptStatus terminalStatus(
            FailureReason reason,
            int attemptNumber
    ) {
        if (validatorViolation(reason)) {
            return AttemptStatus.REJECTED_BY_VALIDATOR;
        }
        if (reason == FailureReason.MODEL_ABSTAINED) {
            return AttemptStatus.ABSTAINED;
        }
        if ((reason == FailureReason.SCHEMA_OUTPUT_INVALID
                || reason == FailureReason.MISSING_RESULT
                || reason == FailureReason.TRUNCATED_OUTPUT)
                && attemptNumber >= MAX_ATTEMPTS) {
            return AttemptStatus.INVALID_OUTPUT;
        }
        if (retryable(reason)) {
            return AttemptStatus.RETRYABLE_FAILURE;
        }
        return AttemptStatus.FAILED;
    }

    private static boolean retryable(FailureReason reason) {
        return switch (reason) {
            case TRANSPORT_UNAVAILABLE,
                 TIMEOUT,
                 OUT_OF_MEMORY,
                 CONTEXT_OVERFLOW,
                 TRUNCATED_OUTPUT,
                 SCHEMA_OUTPUT_INVALID,
                 MISSING_RESULT,
                 UNKNOWN_RUNTIME_FAILURE -> true;
            case MODEL_ABSTAINED,
                 SECURITY_VIOLATION,
                 REFERENCE_OWNERSHIP_VIOLATION,
                 INVENTED_EVIDENCE_OR_LITERAL,
                 CROSS_TASK_SCHEMA,
                 BUDGET_EXHAUSTED,
                 WALL_TIME_EXHAUSTED,
                 CIRCUIT_OPEN,
                 CAPABILITY_MISMATCH,
                 RETRY_DEFERRED,
                 CANCELLED -> false;
        };
    }

    private static boolean validatorViolation(FailureReason reason) {
        return reason == FailureReason.SECURITY_VIOLATION
                || reason
                == FailureReason.REFERENCE_OWNERSHIP_VIOLATION
                || reason
                == FailureReason.INVENTED_EVIDENCE_OR_LITERAL
                || reason == FailureReason.CROSS_TASK_SCHEMA;
    }

    private static Duration deterministicBackoff(
            PushSemanticStageAttempt attempt
    ) {
        long jitterBound = MAX_JITTER.toMillis() + 1;
        long jitter = Math.floorMod(
                Objects.hash(
                        attempt.inputFingerprint(),
                        attempt.attemptNumber()
                ),
                jitterBound
        );
        long exponential = BASE_BACKOFF.toMillis()
                * (1L << (attempt.attemptNumber() - 1));
        return Duration.ofMillis(exponential + jitter);
    }

    public record RetryDecision(
            AttemptStatus failedAttemptStatus,
            boolean retry,
            Integer nextAttemptNumber,
            Duration backoff,
            boolean splitMicroBatch
    ) {

        public RetryDecision {
            failedAttemptStatus = Objects.requireNonNull(
                    failedAttemptStatus,
                    "failedAttemptStatus"
            );
            backoff = Objects.requireNonNull(backoff, "backoff");
            if (retry != (nextAttemptNumber != null)
                    || retry && (nextAttemptNumber < 2
                    || nextAttemptNumber > MAX_ATTEMPTS)
                    || !retry && (!backoff.isZero()
                    || splitMicroBatch)) {
                throw new IllegalArgumentException(
                        "semantic retry decision is inconsistent"
                );
            }
        }
    }
}
