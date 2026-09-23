package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;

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

    public static final String RUN_BUDGET_POLICY_VERSION =
        "profile-snapshot-run-budget-v2";

    public static final int MAX_CALLS_PER_ROW = 19;
    public static final int MAX_TOKENS_PER_ROW = 32_000;
    /**
     * Initial stages, verification and every
     * selected configurable evaluator must fit together.
     * Each rule has its own provider request. A published evaluator binding
     * must not be silently starved by stages which happened to execute earlier
     * for the same row.
     */
    public static final int MAX_CALLS_PER_CONFIGURABLE_ROW = 147;
    public static final int MAX_TOKENS_PER_CONFIGURABLE_ROW = 3_500_000;
    public static final int MAX_CALLS_PER_RUN = 2_000;
    public static final int MAX_TOKENS_PER_RUN = 5_000_000;
    public static final int MAX_VERIFIER_CALLS_PER_ROW = 8;
    public static final int MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW = 128;
    public static final Duration MAX_WALL_TIME = Duration.ofHours(2);

    private final Instant startedAt;
    private final int runCallLimit;
    private final long runTokenLimit;
    private final Duration wallTimeLimit;
    private final Map<String, RowUsage> rowUsage = new HashMap<>();
    private int runCalls;
    private long runTokens;
    private int runConfigurableEvaluatorCalls;

    private PushSemanticPlanningBudget(
        Instant startedAt,
        int runCallLimit,
        long runTokenLimit,
        Duration wallTimeLimit
    ) {
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
        if (runCallLimit < 1 || runTokenLimit < 1) {
            throw new IllegalArgumentException(
                "semantic run budget limits must be positive"
            );
        }
        this.runCallLimit = runCallLimit;
        this.runTokenLimit = runTokenLimit;
        this.wallTimeLimit = Objects.requireNonNull(
            wallTimeLimit,
            "wallTimeLimit"
        );
        if (wallTimeLimit.isZero() || wallTimeLimit.isNegative()) {
            throw new IllegalArgumentException(
                "semantic run wall-time limit must be positive"
            );
        }
    }

    public static PushSemanticPlanningBudget startAt(Instant startedAt) {
        return new PushSemanticPlanningBudget(
            startedAt,
            MAX_CALLS_PER_RUN,
            MAX_TOKENS_PER_RUN,
            MAX_WALL_TIME
        );
    }

    /**
     * Creates a plan-bounded budget from the immutable run snapshot.
     *
     * <p>Each configured evaluator is executed independently and can consume
     * two bounded retries. Multiplying that exact evaluator cardinality by the
     * frozen row count prevents a legitimate full-file audit from being
     * starved by a fixed global constant while preserving per-row, token and
     * provider-timeout bounds.</p>
     */
    public static PushSemanticPlanningBudget forProfileRun(
        Instant activeStartedAt,
        int expectedRows,
        int evaluatorBindings
    ) {
        RunLimits limits = runLimits(expectedRows, evaluatorBindings);
        return new PushSemanticPlanningBudget(
            activeStartedAt,
            limits.calls(),
            limits.tokens(),
            limits.wallTime()
        );
    }

    public static RunLimits runLimits(
        int expectedRows,
        int evaluatorBindings
    ) {
        if (expectedRows < 1 || evaluatorBindings < 1
            || evaluatorBindings
            > MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW) {
            throw new IllegalArgumentException(
                "semantic run snapshot cardinality is invalid"
            );
        }
        int attemptsPerRow = Math.min(
            MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW,
            Math.multiplyExact(
                evaluatorBindings,
                PushSemanticRetryPolicy.MAX_ATTEMPTS
            )
        );
        int calls = Math.multiplyExact(expectedRows, attemptsPerRow);
        long tokensPerRow = Math.min(
            (long) MAX_TOKENS_PER_CONFIGURABLE_ROW,
            Math.multiplyExact(
                Math.multiplyExact(
                    (long) evaluatorBindings,
                    PushSemanticRetryPolicy.MAX_ATTEMPTS
                ),
                PushSemanticTaskRuntimePolicy
                    .CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS
            )
        );
        long tokens = Math.multiplyExact(
            (long) expectedRows,
            tokensPerRow
        );
        Duration providerBound = Duration.ofMillis(Math.multiplyExact(
            (long) calls,
            PushSemanticTaskRuntimePolicy.PROVIDER_TIMEOUT_MILLIS
        ));
        return new RunLimits(
            calls,
            tokens,
            providerBound.compareTo(MAX_WALL_TIME) > 0
                ? providerBound
                : MAX_WALL_TIME
        );
    }

    public synchronized ReservationDecision tryReserve(
        SemanticTaskType taskType,
        Set<String> itemRefs,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        return tryReserve(
            PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            taskType,
            itemRefs,
            inputTokens,
            outputTokens,
            now
        );
    }

    public synchronized ReservationDecision tryReserve(
        String profileSchemaVersion,
        SemanticTaskType taskType,
        Set<String> itemRefs,
        int inputTokens,
        int outputTokens,
        Instant now
    ) {
        boolean configurable = configurableSchema(profileSchemaVersion);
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
        if (now.isAfter(startedAt.plus(wallTimeLimit))) {
            return ReservationDecision.rejected(
                BudgetRejection.WALL_TIME_EXHAUSTED
            );
        }
        if (taskType == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && !configurable) {
            return ReservationDecision.rejected(
                BudgetRejection.CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED
            );
        }
        if (runCalls >= runCallLimit) {
            return ReservationDecision.rejected(
                BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED
            );
        }
        if (runTokens + callTokens > runTokenLimit) {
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
                configurable,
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
        if (taskType == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
            runConfigurableEvaluatorCalls++;
        }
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
            rowUsage.size(),
            runConfigurableEvaluatorCalls
        );
    }

    private static BudgetRejection rowRejection(
        boolean configurable,
        SemanticTaskType taskType,
        RowUsage usage,
        long callTokens
    ) {
        int maxCalls = configurable
            ? MAX_CALLS_PER_CONFIGURABLE_ROW
            : MAX_CALLS_PER_ROW;
        int maxTokens = configurable
            ? MAX_TOKENS_PER_CONFIGURABLE_ROW
            : MAX_TOKENS_PER_ROW;
        if (usage.calls() >= maxCalls) {
            return BudgetRejection.ROW_CALL_BUDGET_EXHAUSTED;
        }
        if (usage.tokens() + callTokens > maxTokens) {
            return BudgetRejection.ROW_TOKEN_BUDGET_EXHAUSTED;
        }
        if (taskType == SemanticTaskType.FINDING_VERIFY
            && usage.verifierCalls()
            >= MAX_VERIFIER_CALLS_PER_ROW) {
            return BudgetRejection.VERIFIER_CALL_BUDGET_EXHAUSTED;
        }
        if (taskType == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && usage.configurableEvaluatorCalls()
            >= MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW) {
            return BudgetRejection
                .CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED;
        }
        return null;
    }

    private static boolean configurableSchema(String profileSchemaVersion) {
        String required = Objects.requireNonNull(
            profileSchemaVersion,
            "profileSchemaVersion"
        );
        if (com.svedentsov.qa.pushquality.domain
            .PushEvaluationProfileSchemaCatalog.managed(required)) {
            return true;
        }
        throw new IllegalArgumentException(
            "unsupported semantic budget profile schema"
        );
    }

    private record RowUsage(
        int calls,
        long tokens,
        int verifierCalls,
        int configurableEvaluatorCalls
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
                configurableEvaluatorCalls
                    + (taskType == SemanticTaskType
                    .CONFIGURABLE_EVALUATOR_EXECUTE ? 1 : 0)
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
        int rows,
        int configurableEvaluatorCalls
    ) {

        public BudgetSnapshot(int runCalls, long runTokens, int rows) {
            this(runCalls, runTokens, rows, 0);
        }
    }

    public record RunLimits(
        int calls,
        long tokens,
        Duration wallTime
    ) {

        public RunLimits {
            if (calls < 1 || tokens < 1) {
                throw new IllegalArgumentException(
                    "semantic run limits must be positive"
                );
            }
            wallTime = Objects.requireNonNull(wallTime, "wallTime");
            if (wallTime.isZero() || wallTime.isNegative()) {
                throw new IllegalArgumentException(
                    "semantic run wall time must be positive"
                );
            }
        }
    }

    public enum BudgetRejection {
        WALL_TIME_EXHAUSTED,
        RUN_CALL_BUDGET_EXHAUSTED,
        RUN_TOKEN_BUDGET_EXHAUSTED,
        ROW_CALL_BUDGET_EXHAUSTED,
        ROW_TOKEN_BUDGET_EXHAUSTED,
        VERIFIER_CALL_BUDGET_EXHAUSTED,
        CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED,
        CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED
    }
}
