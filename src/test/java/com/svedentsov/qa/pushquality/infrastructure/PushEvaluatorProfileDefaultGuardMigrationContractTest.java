package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorProfileDefaultGuardMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V580__Repair_evaluator_profile_default_scope_guard.sql"
    );

    @Test
    void defaultSelectionGuardUsesOnlyTheCanonicalV1Tables() throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "FROM push_evaluator_profile_publications publication",
                "guard_push_evaluator_profile_default_event",
                "trg_push_evaluator_profile_default_events_project_scope"
        );
        assertThat(migration).doesNotContain(
                "FROM push_evaluator_profile_v4_publications publication"
        );
    }

    @Test
    void migrationRemovesTheRemainingV4TriggerAndFunctionNames()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "RENAME TO trg_push_evaluator_profile_publications_append_only",
                "RENAME TO trg_push_evaluator_profile_default_events_append_only",
                "RENAME TO trg_push_evaluator_profile_default_events_project_scope",
                "RENAME TO guard_push_evaluator_profile_default_event",
                "assert_evaluator_profile_default_guard_is_v1"
        );
    }
}
