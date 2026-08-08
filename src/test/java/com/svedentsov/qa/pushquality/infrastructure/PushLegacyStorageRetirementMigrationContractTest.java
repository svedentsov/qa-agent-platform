package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushLegacyStorageRetirementMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V579__Remove_push_quality_legacy_profile_storage.sql"
    );
    private static final Path PROFILE_DRAFT_REPOSITORY = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "PostgresPushProfileDraftRepository.java"
    );

    @Test
    void successorDraftPersistenceDoesNotQueryRetiredTaskBindingTables()
            throws IOException {
        String source = Files.readString(PROFILE_DRAFT_REPOSITORY);

        assertThat(source).doesNotContain(
                "push_evaluation_profile_draft_task_bindings",
                "push_evaluation_profile_version_task_bindings"
        );
    }

    @Test
    void removesOnlyTheRetiredPromptCalibrationAndFamilySpecificStores()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "DROP TABLE push_semantic_task_profile_families",
                "DROP TABLE push_semantic_prompt_artifacts",
                "DROP TABLE push_semantic_task_profile_versions",
                "DROP TABLE push_evaluation_profile_draft_task_bindings",
                "DROP TABLE push_evaluation_profile_version_task_bindings",
                "DROP TABLE push_semantic_acceptance_corpora",
                "DROP TABLE push_semantic_calibration_jobs",
                "DROP TABLE push_semantic_calibration_reports",
                "DROP TABLE push_tone_of_voice_run_contexts",
                "DROP TABLE push_tone_of_voice_row_contexts",
                "DROP TABLE push_evaluator_run_context_snapshots",
                "DROP TABLE push_evaluator_row_context_snapshots",
                "DROP TABLE push_tov_calibration_corpora",
                "DROP TABLE push_tov_calibration_reports",
                "DROP TABLE push_tov_calibration_jobs",
                "DROP TABLE push_evaluator_prompt_legacy_mappings",
                "DROP TABLE push_legacy_profile_retirement_evidence",
                "DROP TABLE push_evaluator_profile_runtime_materializations"
        );

        assertThat(migration).doesNotContain(
                "DROP TABLE push_evaluation_profiles",
                "DROP TABLE push_evaluation_profile_families",
                "DROP TABLE push_evaluation_profile_drafts",
                "DROP TABLE push_evaluation_profile_defaults",
                "DROP TABLE push_evaluation_profile_commands",
                "DROP TABLE push_evaluator_profile_publications",
                "DROP TABLE push_evaluator_profile_default_events",
                "DROP TABLE push_evaluator_definitions",
                "DROP TABLE push_evaluator_prompt_versions"
        );
        assertThat(migration).doesNotMatch(
                "(?is).*DROP\\s+TABLE[^;]+\\s+CASCADE\\s*;.*"
        );
    }

    @Test
    void keepsProjectDictionaryCrudButDiscardsItsOldFamilySpecificData()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "TRUNCATE TABLE\n"
                        + "    push_tov_project_reference_events,",
                "RENAME TO push_project_dictionary_versions",
                "RENAME TO push_project_dictionary_drafts",
                "RENAME TO push_project_dictionary_commands",
                "RENAME TO push_project_dictionary_events",
                "RENAME COLUMN reference_type TO dictionary_type",
                "CHECK (dictionary_type ~ '^[A-Z][A-Z0-9_]{1,47}$')",
                "rename_project_dictionary_constraints",
                "rename_project_dictionary_indexes",
                "CREATE FUNCTION guard_push_project_dictionary_version_mutation()"
        );
        assertThat(migration).doesNotContain(
                "DROP TABLE push_tov_project_reference_versions",
                "DROP TABLE push_tov_project_reference_drafts",
                "DROP TABLE push_tov_project_reference_commands",
                "DROP TABLE push_tov_project_reference_events"
        );
    }

    @Test
    void removesCalibrationStateFromRetainedGenericContracts()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "DROP TABLE push_semantic_calibration_reports",
                "DROP COLUMN calibration_policy",
                "DROP COLUMN ever_calibrated",
                "DROP COLUMN calibration_status",
                "DROP COLUMN calibrated_reliability",
                "DROP COLUMN calibration_profile_version",
                "DROP COLUMN calibration_manifest_digest",
                "SET quality_state = 'DEVELOPMENT_PASSED'",
                "WHERE quality_state = 'CALIBRATED'",
                "CHECK (quality_state IN ('NEEDS_CHECK', 'DEVELOPMENT_PASSED'))",
                "DROP FUNCTION guard_push_evaluator_prompt_version_mutation()",
                "CREATE TRIGGER trg_push_evaluator_prompt_versions_append_only",
                "REVOKE UPDATE (quality_state)",
                "rewrite_retained_push_functions_without_calibration",
                "calibration-specific Push database contract remains after V579"
        );

        assertThat(migration).contains(
                "guard_terminal_push_row_evaluation()",
                "promote_push_evaluation_batch(uuid)",
                "push_quality_product_row_snapshots_v1(uuid,uuid,timestamp with time zone)"
        );
    }

    @Test
    void persistsARealInitialPromptVersionWithoutVirtualBaseUuid()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "ALTER COLUMN base_version_id DROP NOT NULL",
                "CHECK (version_number >= 1)",
                "chk_push_evaluator_prompt_version_lineage",
                "version_number = 1 AND base_version_id IS NULL",
                "version_number >= 2 AND base_version_id IS NOT NULL",
                "generic evaluator prompt version lineage contract is missing"
        );
        assertThat(migration.toLowerCase()).doesNotContain(
                "insert into push_evaluator_prompt_versions"
        );
    }

    @Test
    void renamesTheDictionaryPermissionWithoutDiscardingRoleGrants()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "rename_push_dictionary_permission",
                "WHERE code = 'TOV_REFERENCE_EDIT'",
                "SET code = 'PUSH_QUALITY_DICTIONARY_EDIT'",
                "SET required_permission = 'PUSH_QUALITY_DICTIONARY_EDIT'",
                "DROP CONSTRAINT fk_async_tasks_required_permission",
                "ADD CONSTRAINT fk_async_tasks_required_permission",
                "generic Push dictionary permission was not installed exactly once"
        );
        assertThat(migration).doesNotContain(
                "DELETE FROM iam_permissions\n"
                        + "     WHERE code = 'PUSH_QUALITY_DICTIONARY_EDIT'"
        );
    }

    @Test
    void removesTheRetiredCalibrationPermissionInForeignKeyOrder()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "remove_push_prompt_calibration_permission",
                "SET required_permission = 'PUSH_QUALITY_PROMPT_EDIT'",
                "WHERE required_permission = 'PUSH_QUALITY_PROMPT_CALIBRATE'",
                "DELETE FROM iam_role_permissions",
                "DELETE FROM iam_user_permissions",
                "DELETE FROM iam_permission_dependencies",
                "OR required_permission_id = calibration_permission_id",
                "DELETE FROM iam_permissions",
                "retired Push prompt calibration permission remains after V579"
        );
        assertThat(migration).doesNotContain(
                "DROP TABLE iam_permissions CASCADE",
                "DELETE FROM iam_permissions CASCADE"
        );
    }

    @Test
    void retainsProfileSnapshotsButRemovesHiddenEvaluatorContextStores()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "TRUNCATE TABLE push_profile_v3_publication_snapshots",
                "RENAME TO push_profile_publication_snapshots",
                "push-profile-publication-snapshot-v1",
                "push-profile-builder-form-v1",
                "push-evaluation-profile-v1",
                "CREATE FUNCTION guard_push_profile_evaluator_lifecycle()",
                "DROP TABLE push_evaluator_row_context_snapshots",
                "DROP TABLE push_evaluator_run_context_snapshots",
                "DROP FUNCTION protect_push_evaluator_context_snapshot()"
        );
        assertThat(migration).doesNotContain(
                "DROP TABLE push_profile_v3_publication_snapshots",
                "schema_version = 'push-evaluator-context-v1'"
        );
    }

    @Test
    void doesNotMigrateDisposableCorpusOrLegacySnapshotRows()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "TRUNCATE TABLE push_profile_v3_publication_snapshots",
                "DROP TABLE push_evaluator_row_context_snapshots",
                "DROP TABLE push_evaluator_run_context_snapshots",
                "DROP TABLE push_semantic_acceptance_corpora",
                "DROP TABLE push_tov_calibration_corpora"
        );
        assertThat(migration.toLowerCase()).doesNotContain(
                "insert into push_profile_publication_snapshots",
                "insert into push_semantic_acceptance_corpora",
                "insert into push_tov_calibration_corpora"
        );
    }

    @Test
    void removesAllPreCutoverProfileRunAndDerivativeRows()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "assert_operational_wipe_dependency_closure",
                "the Push operational wipe does not contain every FK child",
                "TRUNCATE TABLE\n"
                        + "    push_agentops_publication_outbox",
                "push_evaluation_profile_families,",
                "push_evaluation_profile_drafts,",
                "push_evaluation_profiles,",
                "push_evaluation_runs,",
                "push_evaluation_rows,",
                "push_evaluator_profile_publications,",
                "push_semantic_llm_exchanges,",
                "push_user_context_snapshots;",
                "pre-cutover Push operational rows remain in",
                "CREATE TEMP TABLE push_v579_retired_run_ids",
                "delete_retired_push_agentops_projections",
                "AgentOps projections of retired Push runs remain after V579"
        );

        assertThat(migration).doesNotContain(
                "TRUNCATE TABLE push_evaluator_definitions",
                "TRUNCATE TABLE push_evaluator_definition_events",
                "TRUNCATE TABLE push_evaluator_prompt_definitions",
                "TRUNCATE TABLE push_evaluator_prompt_artifacts",
                "TRUNCATE TABLE push_evaluator_prompt_versions"
        );
    }

    @Test
    void preservesOnlyResetInfrastructureSingletonsOutsideTheEvaluatorCatalog()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "INSERT INTO push_retention_orphan_scan(scan_key)",
                "ON CONFLICT (scan_key) DO NOTHING",
                "UPDATE push_retention_orphan_scan",
                "SET cursor_key = NULL",
                "lease_owner = NULL",
                "lease_token = NULL",
                "lease_expires_at = NULL",
                "push-filesystem-orphans-v1",
                "push-semantic-filesystem-orphans-v1",
                "Push orphan-scan infrastructure seeds were not cleanly reset"
        );
        assertThat(migration).doesNotContain(
                "TRUNCATE TABLE push_retention_orphan_scan",
                "DROP TABLE push_retention_orphan_scan"
        );
    }

    @Test
    void failsClosedOnUnknownDependenciesAndAssertsTheFinalCatalog()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "assert_no_external_legacy_dependents",
                "a non-legacy relation still references Push legacy storage",
                "assert_push_legacy_storage_removed",
                "required generic Push relation is missing",
                "family-specific Push relation name remains after V579",
                "family-specific Push database behavior remains after V579"
        );
    }
}
