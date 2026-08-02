package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Run-local conservative estimate used while planning semantic work.
 *
 * <p>This estimate never authorizes a provider attempt. The durable
 * {@link SemanticBudgetLedgerPort} is the authoritative admission boundary
 * immediately before execution.</p>
 */
public final class PushSemanticPlanningBudget {

    public static final int MAX_CALLS_PER_ROW = 19;
    public static final int MAX_TOKENS_PER_ROW = 32_000;
    public static final int MAX_CALLS_PER_RUN = 2_000;
    public static final int MAX_TOKENS_PER_RUN = 5_000_000;
    public static final int MAX_VERIFIER_CALLS_PER_ROW = 8;
    public static final int MAX_REMEDIATION_CALLS_PER_ROW = 8;
    public static final Duration MAX_WALL_TIME = Duration.ofHours(2);

    private final Instant startedAt;
    private final Map<String, RowUsage> rowUsage = new HashMap<>();
    private int runCalls;
    private long runTokens;

    private PushSemanticPlanningBudget(Instant startedAt) {
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
    }

    public static PushSemanticPlanningBudget startAt(Instant startedAt) {
        return new PushSemanticPlanningBudget(startedAt);
    }

    public synchronized ReservationDecision tryReserve(
            SemanticTaskType taskType,
            Set<String> itemRefs,
            int inputTokens,
            int outputTokens,
            Instant now
    ) {
        Objects.requireNonNull(taskType, "taskType");
        Objects.requireNonNull(now, "now");
        Set<String> rows = new LinkedHashSet<>(
                Objects.requireNonNull(itemRefs, "itemRefs")
        );
        if (rows.isEmpty()
                || rows.stream().anyMatch(value ->
                value == null || value.isBlank())) {
            throw new IllegalArgumentException(
                    "itemRefs must contain bounded row references"
            );
        }
        if (inputTokens < 1 || outputTokens < 1) {
            throw new IllegalArgumentException(
                    "semantic token reservation must be positive"
            );
        }
        long callTokens = Math.addExact(
                (long) inputTokens,
                outputTokens
        );
        if (now.isAfter(startedAt.plus(MAX_WALL_TIME))) {
            return ReservationDecision.rejected(
                    BudgetRejection.WALL_TIME_EXHAUSTED
            );
        }
        if (runCalls >= MAX_CALLS_PER_RUN) {
            return ReservationDecision.rejected(
                    BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED
            );
        }
        if (runTokens + callTokens > MAX_TOKENS_PER_RUN) {
            return ReservationDecision.rejected(
                    BudgetRejection.RUN_TOKEN_BUDGET_EXHAUSTED
            );
        }
        for (String itemRef : rows) {
            RowUsage usage = rowUsage.getOrDefault(
                    itemRef,
                    RowUsage.EMPTY
            );
            BudgetRejection rejection = rowRejection(
                    taskType,
                    usage,
                    callTokens
            );
            if (rejection != null) {
                return ReservationDecision.rejected(rejection);
            }
        }
        runCalls++;
        runTokens += callTokens;
        for (String itemRef : rows) {
            RowUsage usage = rowUsage.getOrDefault(
                    itemRef,
                    RowUsage.EMPTY
            );
            rowUsage.put(
                    itemRef,
                    usage.add(taskType, callTokens)
            );
        }
        return ReservationDecision.accepted(
                new Reservation(
                        runCalls,
                        callTokens,
                        Set.copyOf(rows)
                )
        );
    }

    public synchronized BudgetSnapshot snapshot() {
        return new BudgetSnapshot(
                runCalls,
                runTokens,
                rowUsage.size()
        );
    }

    private static BudgetRejection rowRejection(
            SemanticTaskType taskType,
            RowUsage usage,
            long callTokens
    ) {
        if (usage.calls() >= MAX_CALLS_PER_ROW) {
            return BudgetRejection.ROW_CALL_BUDGET_EXHAUSTED;
        }
        if (usage.tokens() + callTokens > MAX_TOKENS_PER_ROW) {
            return BudgetRejection.ROW_TOKEN_BUDGET_EXHAUSTED;
        }
        if (taskType == SemanticTaskType.FINDING_VERIFY
                && usage.verifierCalls()
                >= MAX_VERIFIER_CALLS_PER_ROW) {
            return BudgetRejection.VERIFIER_CALL_BUDGET_EXHAUSTED;
        }
        if (taskType == SemanticTaskType.REMEDIATION_PLAN
                && usage.remediationCalls()
                >= MAX_REMEDIATION_CALLS_PER_ROW) {
            return BudgetRejection.REMEDIATION_CALL_BUDGET_EXHAUSTED;
        }
        return null;
    }

    private record RowUsage(
            int calls,
            long tokens,
            int verifierCalls,
            int remediationCalls
    ) {

        private static final RowUsage EMPTY =
                new RowUsage(0, 0L, 0, 0);

        private RowUsage add(
                SemanticTaskType taskType,
                long callTokens
        ) {
            return new RowUsage(
                    calls + 1,
                    tokens + callTokens,
                    verifierCalls
                            + (taskType
                            == SemanticTaskType.FINDING_VERIFY ? 1 : 0),
                    remediationCalls
                            + (taskType
                            == SemanticTaskType.REMEDIATION_PLAN ? 1 : 0)
            );
        }
    }

    public record ReservationDecision(
            boolean accepted,
            Reservation reservation,
            BudgetRejection rejection
    ) {

        private static ReservationDecision accepted(
                Reservation reservation
        ) {
            return new ReservationDecision(
                    true,
                    Objects.requireNonNull(reservation, "reservation"),
                    null
            );
        }

        private static ReservationDecision rejected(
                BudgetRejection rejection
        ) {
            return new ReservationDecision(
                    false,
                    null,
                    Objects.requireNonNull(rejection, "rejection")
            );
        }
    }

    public record Reservation(
            int runCallNumber,
            long reservedTokens,
            Set<String> itemRefs
    ) {

        public Reservation {
            if (runCallNumber < 1 || reservedTokens < 1) {
                throw new IllegalArgumentException(
                        "semantic reservation counters are invalid"
                );
            }
            itemRefs = Set.copyOf(itemRefs);
        }
    }

    public record BudgetSnapshot(
            int runCalls,
            long runTokens,
            int rows
    ) {
    }

    public enum BudgetRejection {
        WALL_TIME_EXHAUSTED,
        RUN_CALL_BUDGET_EXHAUSTED,
        RUN_TOKEN_BUDGET_EXHAUSTED,
        ROW_CALL_BUDGET_EXHAUSTED,
        ROW_TOKEN_BUDGET_EXHAUSTED,
        VERIFIER_CALL_BUDGET_EXHAUSTED,
        REMEDIATION_CALL_BUDGET_EXHAUSTED
    }
}
