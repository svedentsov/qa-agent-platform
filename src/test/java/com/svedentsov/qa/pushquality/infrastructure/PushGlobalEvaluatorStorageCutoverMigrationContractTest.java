package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushGlobalEvaluatorStorageCutoverMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V609__Drop_project_scoped_evaluator_storage.sql"
    );

    @Test
    void dropsOnlyVerifiedEmptyProjectEvaluatorStorageWithoutCascade()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
            "residual_rows <> 0",
            "invalid_publications <> 0",
            "push_evaluator_template_definitions",
            "push_evaluator_template_versions",
            "definition.lifecycle_state <> 'ACTIVE'",
            "DROP TABLE",
            "push_evaluator_definition_events",
            "push_evaluator_definitions",
            "push_evaluator_prompt_versions",
            "push_evaluator_prompt_artifacts",
            "push_evaluator_prompt_definitions",
            "DROP FUNCTION guard_push_evaluator_definition_mutation()",
            "DROP FUNCTION guard_push_numeric_v2_prompt_labels()",
            "to_regclass('public.push_evaluator_definitions') IS NOT NULL"
        ).doesNotContain(
            "DROP TABLE IF EXISTS",
            "DROP FUNCTION IF EXISTS"
        ).doesNotContainPattern(
            "(?is)DROP\\s+TABLE[^;]*\\bCASCADE\\b"
        );
    }
}
