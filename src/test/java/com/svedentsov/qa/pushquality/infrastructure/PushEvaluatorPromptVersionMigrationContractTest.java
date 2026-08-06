package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorPromptVersionMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V543__Create_evaluator_owned_prompt_versions.sql"
    );

    @Test
    void createsEvaluatorOwnedAppendOnlyVersionsWithoutLegacyRewrite()
            throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_prompt_definitions")
                .contains("CREATE TABLE push_evaluator_prompt_artifacts")
                .contains("CREATE TABLE push_evaluator_prompt_versions")
                .contains("REFERENCES test_case_projects(id)")
                .contains("version_number >= 2")
                .contains("push_evaluator_prompt_versions_append_only")
                .contains("PROJECT_DEFAULT")
                .contains("PINNED")
                .contains("model_ref IS NOT NULL")
                .doesNotContain("UPDATE push_semantic_task_profile_versions")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_semantic_task_profile_versions");
    }

    @Test
    void currentPointerIsRevisionFencedAndCannotRewriteIdentity()
            throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("NEW.definition_revision "
                        + "<> OLD.definition_revision + 1")
                .contains("NEW.current_version_id IS NOT DISTINCT FROM "
                        + "OLD.current_version_id")
                .contains("NEW.evaluator_code IS DISTINCT FROM "
                        + "OLD.evaluator_code")
                .contains("ON DELETE RESTRICT");
    }
}
