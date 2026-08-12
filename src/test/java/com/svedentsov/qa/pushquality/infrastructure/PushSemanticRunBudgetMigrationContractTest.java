package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticRunBudgetMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V593__Bind_semantic_budget_to_frozen_run_plan.sql"
    );

    @Test
    void derivesBoundedRunLimitsFromFrozenRowsAndEvaluatorBindings()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("run.total_rows")
            .contains("{profileRuntime,evaluatorPublication,bindings}")
            .contains("evaluator_binding_count > 128")
            .contains("attempts_per_row := LEAST(128")
            .contains("evaluator_binding_count * 2")
            .contains("run_call_limit := expected_rows::BIGINT")
            .contains("run_token_limit := expected_rows::BIGINT")
            .contains("evaluator_binding_count::BIGINT * 2 * 24576")
            .contains("run_reserved_calls >= run_call_limit")
            .contains("requested_tokens > run_token_limit")
            .contains(
                "position('run_reserved_calls >= 2000' IN "
                    + "function_definition) <> 0"
            )
            .contains(
                "position('requested_tokens > 5000000' IN "
                    + "function_definition) <> 0"
            );
    }

    @Test
    void excludesExplicitPauseIntervalsWithoutWeakeningAttemptBounds()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("USER_PAUSE_REQUESTED")
            .contains("USER_RESUMED")
            .contains("paused_duration + run_wall_time")
            .contains("row_call_limit := 147")
            .contains("row_token_limit := 3500000")
            .contains("row_configurable_evaluator_calls >= 128")
            .contains("p_reserved_input_tokens < 1")
            .contains("p_reserved_output_tokens < 1")
            .doesNotContain("DELETE FROM push_semantic_budget")
            .doesNotContain("UPDATE public.push_semantic_budget_reservations");
    }
}
