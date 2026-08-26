package com.svedentsov.qa.pushquality.application;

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
    void oneHundredThousandRowsWithOneEvaluatorRemainInsidePlanBoundBudget() {
        Instant startedAt = Instant.parse("2026-08-04T03:00:00Z");
        PushSemanticPlanningBudget budget =
                PushSemanticPlanningBudget.forProfileRun(
                        startedAt,
                        TOTAL_ROWS,
                        1
                );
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
                assertThat(decision.rejection()).isNull();
            }
        }

        var snapshot = budget.snapshot();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        assertThat(accepted).hasValue(TOTAL_ROWS);
        assertThat(rejected).hasValue(0);
        assertThat(snapshot.runCalls()).isEqualTo(TOTAL_ROWS);
        assertThat(snapshot.configurableEvaluatorCalls()).isEqualTo(
                TOTAL_ROWS
        );
        assertThat(snapshot.rows()).isEqualTo(TOTAL_ROWS);
        assertThat(snapshot.runTokens()).isEqualTo(
                (long) TOTAL_ROWS
                        * (INPUT_TOKENS + OUTPUT_TOKENS)
        );
        assertThat(elapsed).isLessThan(Duration.ofSeconds(10));
    }

    @Test
    void uploadedFileCanRunEveryOneOfFiftyOneChecksForAllRows() {
        Instant startedAt = Instant.parse("2026-08-12T04:00:00Z");
        int rows = 76;
        int evaluators = 51;
        var limits = PushSemanticPlanningBudget.runLimits(
                rows,
                evaluators
        );
        PushSemanticPlanningBudget budget =
                PushSemanticPlanningBudget.forProfileRun(
                        startedAt,
                        rows,
                        evaluators
                );

        for (int row = 1; row <= rows; row++) {
            for (int evaluator = 1; evaluator <= evaluators; evaluator++) {
                assertThat(budget.tryReserve(
                        PushEvaluationProfileSchemaCatalog.CURRENT,
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        Set.of("row-" + row),
                        INPUT_TOKENS,
                        OUTPUT_TOKENS,
                        startedAt
                ).accepted()).isTrue();
            }
        }

        assertThat(budget.snapshot().runCalls()).isEqualTo(rows * evaluators);
        assertThat(budget.snapshot().rows()).isEqualTo(rows);
        assertThat(limits.calls()).isEqualTo(9_728);
        assertThat(limits.tokens()).isEqualTo(266_000_000L);
        assertThat(limits.wallTime()).isEqualTo(
                Duration.ofSeconds(875_520)
        );
    }
}
