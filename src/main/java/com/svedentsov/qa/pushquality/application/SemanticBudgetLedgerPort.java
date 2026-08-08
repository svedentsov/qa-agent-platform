package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable, attempt-scoped reservation boundary for semantic provider usage.
 *
 * <p>The planning budget remains a cheap admission estimate. This ledger is
 * authoritative for every attempt that can reach the provider and therefore
 * survives worker restarts, checkpoints and fresh retries.</p>
 */
public interface SemanticBudgetLedgerPort {

    int MAX_CALLS_PER_ROW = PushSemanticPlanningBudget.MAX_CALLS_PER_ROW;
    int MAX_TOKENS_PER_ROW = PushSemanticPlanningBudget.MAX_TOKENS_PER_ROW;
    int MAX_CALLS_PER_CONFIGURABLE_ROW =
            PushSemanticPlanningBudget.MAX_CALLS_PER_CONFIGURABLE_ROW;
    int MAX_TOKENS_PER_CONFIGURABLE_ROW =
            PushSemanticPlanningBudget.MAX_TOKENS_PER_CONFIGURABLE_ROW;
    int MAX_CALLS_PER_RUN = PushSemanticPlanningBudget.MAX_CALLS_PER_RUN;
    int MAX_TOKENS_PER_RUN = PushSemanticPlanningBudget.MAX_TOKENS_PER_RUN;
    int MAX_VERIFIER_CALLS_PER_ROW =
            PushSemanticPlanningBudget.MAX_VERIFIER_CALLS_PER_ROW;
    int MAX_REMEDIATION_CALLS_PER_ROW =
            PushSemanticPlanningBudget.MAX_REMEDIATION_CALLS_PER_ROW;
    int MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW =
            PushSemanticPlanningBudget.MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW;

    Mono<ReservationDecision> reserve(ReservationCommand command);

    Mono<UsageWriteResult> recordUsage(UsageTelemetry telemetry);

    Mono<BudgetSnapshot> snapshot(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId
    );

    record ReservationCommand(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID semanticBatchId,
            UUID semanticExecutionId,
            UUID attemptId,
            SemanticTaskType taskType,
            int reservedInputTokens,
            int reservedOutputTokens
    ) {

        public ReservationCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(
                    semanticExecutionId,
                    "semanticExecutionId"
            );
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(taskType, "taskType");
            if (reservedInputTokens < 1 || reservedOutputTokens < 1) {
                throw new IllegalArgumentException(
                        "semantic budget reservation must be positive"
                );
            }
            Math.addExact(
                    (long) reservedInputTokens,
                    reservedOutputTokens
            );
        }

        public long reservedTokens() {
            return (long) reservedInputTokens + reservedOutputTokens;
        }
    }

    record ReservationDecision(
            boolean accepted,
            boolean replay,
            BudgetRejection rejection,
            BudgetSnapshot snapshot
    ) {

        public ReservationDecision {
            Objects.requireNonNull(snapshot, "snapshot");
            if (accepted == (rejection != null)
                    || !accepted && replay) {
                throw new IllegalArgumentException(
                        "semantic budget decision is inconsistent"
                );
            }
        }
    }

    record UsageTelemetry(
            UUID attemptId,
            int inputTokens,
            int outputTokens
    ) {

        public UsageTelemetry {
            Objects.requireNonNull(attemptId, "attemptId");
            if (inputTokens < 0 || outputTokens < 0) {
                throw new IllegalArgumentException(
                        "semantic usage telemetry cannot be negative"
                );
            }
        }
    }

    record UsageWriteResult(
            UUID attemptId,
            int inputTokens,
            int outputTokens,
            boolean replay,
            Instant recordedAt
    ) {

        public UsageWriteResult {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(recordedAt, "recordedAt");
            if (inputTokens < 0 || outputTokens < 0) {
                throw new IllegalArgumentException(
                        "stored semantic usage cannot be negative"
                );
            }
        }
    }

    record BudgetSnapshot(
            Instant budgetStartedAt,
            int runReservedCalls,
            int runConfigurableEvaluatorCalls,
            long runReservedTokens,
            long runActualInputTokens,
            long runActualOutputTokens,
            int runTelemetryAttempts,
            int rowReservedCalls,
            long rowReservedTokens,
            int rowVerifierCalls,
            int rowRemediationCalls,
            int rowConfigurableEvaluatorCalls,
            long rowActualInputTokens,
            long rowActualOutputTokens,
            int rowTelemetryAttempts
    ) {

        public BudgetSnapshot {
            Objects.requireNonNull(budgetStartedAt, "budgetStartedAt");
            if (runReservedCalls < 0
                    || runReservedTokens < 0
                    || runConfigurableEvaluatorCalls < 0
                    || runActualInputTokens < 0
                    || runActualOutputTokens < 0
                    || runTelemetryAttempts < 0
                    || rowReservedCalls < 0
                    || rowReservedTokens < 0
                    || rowVerifierCalls < 0
                    || rowRemediationCalls < 0
                    || rowConfigurableEvaluatorCalls < 0
                    || rowActualInputTokens < 0
                    || rowActualOutputTokens < 0
                    || rowTelemetryAttempts < 0) {
                throw new IllegalArgumentException(
                        "semantic budget snapshot cannot be negative"
                );
            }
        }

        public BudgetSnapshot(
                Instant budgetStartedAt,
                int runReservedCalls,
                long runReservedTokens,
                long runActualInputTokens,
                long runActualOutputTokens,
                int runTelemetryAttempts,
                int rowReservedCalls,
                long rowReservedTokens,
                int rowVerifierCalls,
                int rowRemediationCalls,
                long rowActualInputTokens,
                long rowActualOutputTokens,
                int rowTelemetryAttempts
        ) {
            this(
                    budgetStartedAt,
                    runReservedCalls,
                    0,
                    runReservedTokens,
                    runActualInputTokens,
                    runActualOutputTokens,
                    runTelemetryAttempts,
                    rowReservedCalls,
                    rowReservedTokens,
                    rowVerifierCalls,
                    rowRemediationCalls,
                    0,
                    rowActualInputTokens,
                    rowActualOutputTokens,
                    rowTelemetryAttempts
            );
        }
    }

    enum BudgetRejection {
        WALL_TIME_EXHAUSTED,
        RUN_CALL_BUDGET_EXHAUSTED,
        RUN_TOKEN_BUDGET_EXHAUSTED,
        ROW_CALL_BUDGET_EXHAUSTED,
        ROW_TOKEN_BUDGET_EXHAUSTED,
        VERIFIER_CALL_BUDGET_EXHAUSTED,
        REMEDIATION_CALL_BUDGET_EXHAUSTED,
        CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED,
        CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED
    }
}
