package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushConfigurableEvaluatorTaskMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V576__Generalize_configurable_evaluator_semantic_task.sql"
    );

    @Test
    void replacesTheFamilySpecificTaskWithTheCommonEvaluatorTask()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "TONE_OF_VOICE_EVALUATE",
                "CONFIGURABLE_EVALUATOR_EXECUTE",
                "configurable_evaluator_task_constraints",
                "column_name IN ('task_type', 'semantic_task_type')",
                "pg_get_functiondef",
                "DROP FUNCTION public.reserve_push_semantic_budget_attempt_schema_aware",
                "PERFORM public.reconcile_application_security_definer_privileges()"
        );
    }

    @Test
    void preservesTheExistingBudgetAndRenamesItsPublicResultFields()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "row_call_limit := 44",
                "row_token_limit := 770048",
                "row_tone_of_voice_calls >= 25",
                "CONFIGURABLE_EVALUATOR_TASK_NOT_ADMITTED",
                "CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED",
                "replace(",
                "'tone_of_voice'",
                "'configurable_evaluator'"
        );
    }

    @Test
    void failsIfAnyOldTaskValueRemainsAfterMigration() throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "assert_family_specific_task_removed",
                "family-specific semantic task constraint remains after v576",
                "family-specific semantic task rows remain in %.%"
        );
    }
}
