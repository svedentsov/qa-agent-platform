package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.AttemptStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt.FailureReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Bounded retry classifier. Stochastic output-contract failures get one
 * fresh immutable retry with an explicit format contract. A grounding-only
 * evidence failure retains its separate bounded repair policy because its
 * rejected output is never projected; ownership and security violations
 * remain fail-fast.
 */
@Component
public final class PushSemanticRetryPolicy {

    public static final String VERSION = "semantic-retry-v14";
    public static final int MAX_ATTEMPTS = 3;
    static final int MAX_OUTPUT_CONTRACT_ATTEMPTS = 2;
    static final int MAX_GROUNDING_REPAIR_ATTEMPTS = 3;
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
        boolean retry = mayRetry(reason)
            && failedAttempt.attemptNumber() < maxAttempts(reason);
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
        if (reason == FailureReason.INVENTED_EVIDENCE_OR_LITERAL
            && attemptNumber < MAX_GROUNDING_REPAIR_ATTEMPTS) {
            return AttemptStatus.RETRYABLE_FAILURE;
        }
        if (validatorViolation(reason)) {
            return AttemptStatus.REJECTED_BY_VALIDATOR;
        }
        if (reason == FailureReason.MODEL_ABSTAINED) {
            return AttemptStatus.ABSTAINED;
        }
        if ((reason == FailureReason.SCHEMA_OUTPUT_INVALID
            || reason == FailureReason.MISSING_RESULT)
            && attemptNumber >= MAX_OUTPUT_CONTRACT_ATTEMPTS) {
            return AttemptStatus.INVALID_OUTPUT;
        }
        if (reason == FailureReason.TRUNCATED_OUTPUT
            && attemptNumber >= MAX_ATTEMPTS) {
            return AttemptStatus.INVALID_OUTPUT;
        }
        if (mayRetry(reason)) {
            return AttemptStatus.RETRYABLE_FAILURE;
        }
        return AttemptStatus.FAILED;
    }

    static boolean mayRetry(FailureReason reason) {
        return switch (reason) {
            case TRANSPORT_UNAVAILABLE,
                 TIMEOUT,
                 OUT_OF_MEMORY,
                 CONTEXT_OVERFLOW,
                 TRUNCATED_OUTPUT,
                 SCHEMA_OUTPUT_INVALID,
                 MISSING_RESULT,
                 INVENTED_EVIDENCE_OR_LITERAL -> true;
            case MODEL_ABSTAINED,
                 REFERENCE_OWNERSHIP_VIOLATION,
                 SECURITY_VIOLATION,
                 CROSS_TASK_SCHEMA,
                 PROJECT_CALL_BUDGET_EXHAUSTED,
                 PROJECT_TOKEN_BUDGET_EXHAUSTED,
                 BUDGET_EXHAUSTED,
                 WALL_TIME_EXHAUSTED,
                 CIRCUIT_OPEN,
                 CAPABILITY_MISMATCH,
                 RETRY_DEFERRED,
                 CANCELLED,
                 UNKNOWN_RUNTIME_FAILURE -> false;
        };
    }

    /**
     * Decides whether a persisted attempt may resume with its next immutable
     * attempt after replay. An interrupted upstream call has an unknown effect,
     * including historical RETRYABLE_FAILURE/UNKNOWN markers. Never redispatch
     * that outcome. The policy version also fingerprints the explicit output
     * contract and bounded retry count; recovery itself never redispatches an
     * attempt whose provider effect is unknown.
     */
    static boolean mayResumeDurableAttempt(
        PushSemanticStageAttempt attempt
    ) {
        Objects.requireNonNull(attempt, "attempt");
        if (attempt.status() == AttemptStatus.QUEUED) {
            return true;
        }
        if (attempt.status() != AttemptStatus.RETRYABLE_FAILURE
            || attempt.failureReason() == null) {
            return false;
        }
        FailureReason reason = attempt.failureReason();
        if (reason == FailureReason.UNKNOWN_RUNTIME_FAILURE) {
            return false;
        }
        return mayRetry(reason)
            && attempt.attemptNumber() < maxAttempts(reason);
    }

    private static int maxAttempts(FailureReason reason) {
        if (reason == FailureReason.INVENTED_EVIDENCE_OR_LITERAL) {
            return MAX_GROUNDING_REPAIR_ATTEMPTS;
        }
        return reason == FailureReason.SCHEMA_OUTPUT_INVALID
            || reason == FailureReason.MISSING_RESULT
            ? MAX_OUTPUT_CONTRACT_ATTEMPTS
            : MAX_ATTEMPTS;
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
