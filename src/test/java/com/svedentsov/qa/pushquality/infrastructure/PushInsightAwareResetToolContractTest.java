package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-reset-contract")
class PushInsightAwareResetToolContractTest {

    private static final Path COMMAND = Path.of(
            "scripts/push-quality/Reset-PushQualityOperationalV2.ps1"
    );
    private static final Path RESET_SQL = Path.of(
            "scripts/push-quality/reset-push-quality-operational-v2.sql"
    );

    @Test
    void commandIsLocalDryRunByDefaultAndRequiresExactConfirmation()
            throws Exception {
        String command = Files.readString(COMMAND);

        assertThat(command)
                .contains("[ValidateSet('local')]")
                .contains("[switch]$Execute")
                .contains("if (-not $Execute)")
                .contains("RESET-PUSH-V2-")
                .contains("ConfirmationToken -cne $expectedToken")
                .contains("SkipSnapshotForDisposableLocal")
                .contains("AbandonStaleActiveWorkForDisposableLocal")
                .contains("[long](@(Invoke-Postgres")
                .doesNotContain("[long](Invoke-Postgres")
                .contains("artifactContainerName")
                .contains("application container is stopped")
                .contains("allow_stale_active_work")
                .contains("Active work exists")
                .contains("push-quality-operational-reset-v2");
    }

    @Test
    void commandInventoriesDatabaseAndOrphanUuidDirectoriesWithoutBroadGlobDelete()
            throws Exception {
        String command = Files.readString(COMMAND);

        assertThat(command)
                .contains("Get-ForeignKeyDependencyGraph")
                .contains("WITH RECURSIVE")
                .contains("FROM pg_constraint")
                .contains("foreignKeyDependencyGraph")
                .contains("foreignKeyUnclassifiedTables")
                .contains("foreignKeyPreserveEdges")
                .contains("NO_GO_UNCLASSIFIED_TABLES")
                .contains("FK-derived purge manifest contains unclassified push tables")
                .contains("Get-ArtifactRunCoordinates")
                .contains("artifactRunCoordinates")
                .contains("????????-????-????-????-????????????")
                .contains("if [ -L \"$run_path\" ]; then exit 67; fi")
                .contains("find \"$target\" -type l")
                .contains("find \"$target\" -type f -exec rm -- {} +")
                .contains("ResumeManifestPath")
                .doesNotContain("Remove-Item -Recurse")
                .doesNotContain("rm -rf");
    }

    @Test
    void sqlUsesExactSelectionsAndNeverTruncatesPreservedConfiguration()
            throws Exception {
        String sql = Files.readString(RESET_SQL);

        assertThat(sql)
                .contains("reset_selected_runs")
                .contains("reset_selected_content_revisions")
                .contains("reset_selected_semantic_artifacts")
                .contains("PUSH_QUALITY_RESET_ACTIVE_WORK_PRESENT")
                .contains("allow_stale_active_work")
                .contains("PUSH_QUALITY_RESET_RECONCILIATION_FAILED")
                .contains("PUSH_QUALITY_RESET_CONTENT_LINEAGE_BLOCKED")
                .contains("DISABLE TRIGGER trg_push_direct_delete_guard")
                .contains("ENABLE TRIGGER trg_push_direct_delete_guard")
                .contains("DISABLE TRIGGER trg_push_user_context_snapshots_immutable")
                .contains("ENABLE TRIGGER trg_push_user_context_snapshots_immutable")
                .contains("DISABLE TRIGGER trg_push_project_operational_observations_immutable")
                .contains("ENABLE TRIGGER trg_push_project_operational_observations_immutable")
                .containsSubsequence(
                        "ALTER TABLE push_user_context_snapshots",
                        "DISABLE TRIGGER trg_push_direct_delete_guard",
                        "ALTER TABLE push_user_context_snapshots",
                        "ENABLE TRIGGER trg_push_direct_delete_guard"
                )
                .containsSubsequence(
                        "ALTER TABLE push_project_operational_observations",
                        "DISABLE TRIGGER trg_push_direct_delete_guard",
                        "ALTER TABLE push_project_operational_observations",
                        "ENABLE TRIGGER trg_push_direct_delete_guard"
                )
                .containsSubsequence(
                        "ALTER TABLE push_content_revisions",
                        "DISABLE TRIGGER trg_push_content_revisions_immutable",
                        "ALTER TABLE push_content_revisions",
                        "DISABLE TRIGGER trg_push_direct_delete_guard",
                        "DELETE FROM push_content_revisions",
                        "ALTER TABLE push_content_revisions",
                        "ENABLE TRIGGER trg_push_content_revisions_immutable",
                        "ALTER TABLE push_content_revisions",
                        "ENABLE TRIGGER trg_push_direct_delete_guard"
                )
                .contains("DELETE FROM push_quality_dataset_test_runs")
                .contains("DELETE FROM push_quality_dataset_quality_runs")
                .doesNotContainIgnoringCase("TRUNCATE")
                .doesNotContain("DELETE FROM push_quality_datasets")
                .doesNotContain("DELETE FROM push_quality_dataset_items")
                .doesNotContain("DELETE FROM push_evaluation_profiles")
                .doesNotContain("DELETE FROM push_evaluator_template_versions");
    }
}
