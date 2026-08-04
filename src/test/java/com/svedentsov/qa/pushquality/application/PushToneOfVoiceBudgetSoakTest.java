package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget
        .BudgetRejection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-soak")
class PushToneOfVoiceBudgetSoakTest {

    private static final int TOTAL_ROWS = 100_000;
    private static final int INPUT_TOKENS = 1_000;
    private static final int OUTPUT_TOKENS = 256;

    @Test
    void oneHundredThousandRowsRemainInsideRunCallAndTokenBudgets() {
        Instant startedAt = Instant.parse("2026-08-04T03:00:00Z");
        PushSemanticPlanningBudget budget =
                PushSemanticPlanningBudget.startAt(startedAt);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        long started = System.nanoTime();

        for (int row = 1; row <= TOTAL_ROWS; row++) {
            var decision = budget.tryReserve(
                    PushEvaluationProfileSchemaCatalog.CURRENT,
                    SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                    Set.of("row-" + row),
                    INPUT_TOKENS,
                    OUTPUT_TOKENS,
                    startedAt
            );
            if (decision.accepted()) {
                accepted.incrementAndGet();
            } else {
                rejected.incrementAndGet();
                assertThat(decision.rejection()).isEqualTo(
                        BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED
                );
            }
        }

        var snapshot = budget.snapshot();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        assertThat(accepted).hasValue(
                PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
        );
        assertThat(rejected).hasValue(
                TOTAL_ROWS - PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
        );
        assertThat(snapshot.runCalls()).isEqualTo(
                PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
        );
        assertThat(snapshot.configurableEvaluatorCalls()).isEqualTo(
                PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
        );
        assertThat(snapshot.rows()).isEqualTo(
                PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
        );
        assertThat(snapshot.runTokens()).isEqualTo(
                (long) PushSemanticPlanningBudget.MAX_CALLS_PER_RUN
                        * (INPUT_TOKENS + OUTPUT_TOKENS)
        ).isLessThanOrEqualTo(
                PushSemanticPlanningBudget.MAX_TOKENS_PER_RUN
        );
        assertThat(elapsed).isLessThan(Duration.ofSeconds(10));
    }
}
