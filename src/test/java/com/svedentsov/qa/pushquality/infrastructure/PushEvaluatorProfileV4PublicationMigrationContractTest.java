package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorProfileV4PublicationMigrationContractTest {

    @Test
    void createsAppendOnlyV4LineageWithoutTouchingLegacySnapshots()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V555__Create_push_evaluator_profile_v4_publications.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_profile_v4_publications")
                .contains("evaluator_bindings_json JSONB NOT NULL")
                .contains("execution_plan_digest CHAR(64) NOT NULL")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("ALTER TABLE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void backfillsOnlyExactPinnedV3SnapshotsAndNeverResolvesLatest()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V556__Backfill_v4_publications_from_exact_v3_snapshots.sql"
        ));

        assertThat(sql)
                .contains("push-profile-v3-publication-snapshot-v2")
                .contains("push-profile-v3-publication-snapshot-v3")
                .contains("evaluatorVersionId")
                .contains("definitionDigest")
                .contains("ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING")
                .contains("snapshot.created_at")
                .doesNotContain("push-profile-v3-publication-snapshot-v1")
                .doesNotContain("UPDATE push_evaluation_profiles")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void backfillsSnapshotV2OnlyFromOneExactSameProjectDigestIdentity()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V557__Backfill_v4_publications_from_unambiguous_"
                        + "v3_digest_lineage.sql"
        ));

        assertThat(sql)
                .contains("push-profile-v3-publication-snapshot-v2")
                .contains("push-profile-v3-publication-snapshot-v3")
                .contains("GROUP BY project_id, evaluator_code, definition_digest")
                .contains("HAVING COUNT(*) = 1")
                .contains("identity.definition_digest = v2.value ->> 'definitionDigest'")
                .contains("HAVING COUNT(*) = MAX(v2.evaluator_count)")
                .contains("ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING")
                .doesNotContain("ORDER BY created_at DESC")
                .doesNotContain("UPDATE push_evaluation_profiles")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void backfillsOnlyCompleteV2TaskLineageWithoutReadingLatestDefinitions()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V558__Backfill_v4_publications_from_v2_"
                        + "task_binding_lineage.sql"
        ));

        assertThat(sql)
                .contains("push-evaluation-profile-v2")
                .contains("task.task_profile_version_id")
                .contains("pcqg-e9-v2-built-in-task-binding")
                .contains("pcqg-e9-v2-task-binding-definition-v1")
                .contains("HAVING COUNT(*) = 5")
                .contains("COUNT(DISTINCT evaluator_code) = 5")
                .contains("ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING")
                .doesNotContain("push_evaluator_prompt_definitions")
                .doesNotContain("ORDER BY created_at DESC")
                .doesNotContain("UPDATE push_evaluation_profiles")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void createsScopedAppendOnlyV4DefaultSelectionEventsWithoutChangingLegacyDefaults()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V559__Create_push_evaluator_profile_v4_default_events.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_profile_v4_default_events")
                .contains("selected_by VARCHAR(255) NOT NULL")
                .contains("guard_push_evaluator_profile_v4_default_event()")
                .contains("publication.project_id = NEW.project_id")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("UPDATE push_evaluation_profile_defaults")
                .doesNotContain("DELETE FROM push_evaluation_profile_defaults")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void addsAForwardOnlyRawTextFreeRuntimeSnapshotToV4Publications()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V560__Add_v4_runtime_configuration_snapshots.sql"
        ));

        assertThat(sql)
                .contains("ADD COLUMN runtime_configuration_json JSONB NOT NULL")
                .contains("DEFAULT 'null'::jsonb")
                .contains("jsonb_typeof(runtime_configuration_json) = 'object'")
                .doesNotContain("UPDATE push_evaluator_profile_v4_publications")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void addsAppendOnlySidecarsForOnlyExactPreRuntimePublications()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V562__Create_v4_runtime_materialization_sidecars.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_profile_v4_runtime_materializations")
                .contains("FOREIGN KEY (publication_id, project_id, execution_plan_digest)")
                .contains("REFERENCES push_evaluator_profile_v4_publications")
                .contains("jsonb_typeof(runtime_configuration_json) = 'object'")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("UPDATE push_evaluator_profile_v4_publications")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void recordsOnlyRawTextFreeTestOnlyDeletionDecisionsForUnmigratableProfiles()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V565__Create_push_legacy_profile_retirement_evidence.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE push_legacy_profile_retirement_evidence")
                .contains("disposition IN ('DELETE_TEST_ONLY', 'RETAIN')")
                .contains("'TEST_ONLY', 'PRODUCTION_OR_UNKNOWN', 'REQUIRED_AUDIT'")
                .contains("OR data_classification = 'TEST_ONLY'")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("profile_configuration")
                .doesNotContain("raw_push_content")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }

    @Test
    void permitsPublishedProfileDeletionOnlyAfterMatchingTestOnlyEvidence()
            throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V566__Permit_only_evidenced_test_profile_retirement.sql"
        ));

        assertThat(sql)
                .contains("TG_OP = 'DELETE'")
                .contains("evidence.disposition = 'DELETE_TEST_ONLY'")
                .contains("evidence.data_classification = 'TEST_ONLY'")
                .contains("evidence.legacy_profile_version = OLD.version")
                .contains("evidence.legacy_profile_schema_version = OLD.profile_schema_version")
                .contains("published push evaluation profiles are immutable")
                .doesNotContain("DELETE FROM")
                .doesNotContain("DROP TABLE");
    }
}
