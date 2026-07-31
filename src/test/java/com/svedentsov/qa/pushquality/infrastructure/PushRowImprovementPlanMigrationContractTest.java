package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRowImprovementPlanMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V483__Harden_push_row_improvement_plan_placeholder.sql"
    );

    @Test
    void backfillsOnlyTheKnownEmptyPlaceholder() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("WHERE improvement_plan_json = '{}'::jsonb")
                .contains("'status', 'NOT_AVAILABLE'")
                .contains(
                        "'reasonCode', "
                                + "'SEMANTIC_EVALUATION_INCOMPLETE'"
                )
                .contains("'generatedRewriteAvailable', FALSE")
                .contains("'definitionVersion', 'push-remediation-v1'");
    }

    @Test
    void rejectsNullCheckResultsAndPreservesTerminalGuard()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains(
                        "LOCK TABLE push_row_evaluations "
                                + "IN ACCESS EXCLUSIVE MODE"
                )
                .contains(
                        "ALTER COLUMN improvement_plan_json SET DEFAULT"
                )
                .contains(
                        "DROP CONSTRAINT "
                                + "chk_push_row_evaluations_remediation_plan"
                )
                .contains("improvement_plan_json ?& ARRAY[")
                .contains(
                        "improvement_plan_json "
                                + "-> 'generatedRewriteAvailable'"
                )
                .contains(") = 'boolean'")
                .contains(") IS TRUE)")
                .contains(
                        "DROP TRIGGER IF EXISTS "
                                + "trg_push_row_evaluations_terminal_immutable"
                )
                .contains(
                        "CREATE TRIGGER "
                                + "trg_push_row_evaluations_terminal_immutable"
                )
                .contains(
                        "EXECUTE FUNCTION "
                                + "guard_terminal_push_row_evaluation()"
                );
    }
}
