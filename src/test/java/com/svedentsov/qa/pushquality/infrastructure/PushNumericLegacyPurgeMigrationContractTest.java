package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericLegacyPurgeMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V606__Purge_legacy_numeric_cutover_data.sql"
    );

    @Test
    void physicallyPurgesOnlyLegacyRowsAndRecordsExactFilesystemCleanup()
        throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
            .contains("push_numeric_cutover_purge_manifests")
            .contains("push_numeric_cutover_purge_artifacts")
            .contains("artifact_kind IN ('RUN_DIRECTORY', 'PROMPT_ARTIFACT')")
            .contains("deletion_state IN ('PENDING', 'DELETED', 'FAILED')")
            .contains("legacy purge refuses non-terminal runs")
            .contains("push_numeric_v2_runtime_eligible")
            .contains("push_numeric_v2_publication_eligible")
            .contains("DELETE FROM push_evaluation_profiles")
            .contains("DELETE FROM push_evaluator_prompt_versions")
            .contains("DELETE FROM push_evaluator_prompt_artifacts")
            .contains("DELETE FROM push_evaluator_definitions")
            .contains("DELETE FROM push_evaluator_template_versions")
            .contains("VALIDATE CONSTRAINT")
            .contains("deterministicEvaluatorsPreserved")
            .contains("filesystemCleanupRequired")
            .contains("legacy profile remains after physical purge")
            .contains("legacy prompt version remains after physical purge")
            .contains("legacy template version remains after physical purge")
            .contains("selectable nonnumeric profile remains after purge")
            .contains("template labels are not fully numeric v2");

        assertThat(sql)
            .doesNotContain("DROP TABLE push_evaluation_runs")
            .doesNotContain("TRUNCATE")
            .doesNotContain("CASCADE;")
            .doesNotContain("findLatestPublished")
            .doesNotContain("ORDER BY version_number DESC")
            .doesNotContain("MAX(version_number)");
    }

    @Test
    void keepsTheCleanupTargetsScopeBoundAndAuditable() throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql)
            .contains("'pushquality://projects/' || project_id::TEXT")
            .contains("|| '/runs/' || run_id::TEXT")
            .contains("|| '/evaluator-prompts/' || evaluator_code")
            .contains("|| '/' || artifact_id::TEXT")
            .contains("UNIQUE (artifact_locator)")
            .contains("REVOKE ALL ON push_numeric_cutover_purge_manifests")
            .contains("REVOKE ALL ON push_numeric_cutover_purge_artifacts")
            .contains("GRANT SELECT ON push_numeric_cutover_purge_manifests")
            .contains("GRANT UPDATE (deletion_state, deleted_at, error_text)")
            .contains("plaintext_sha256 ~ '^[0-9a-f]{64}$'")
            .contains("plaintext_bytes BETWEEN 1 AND 16384");
    }
}
