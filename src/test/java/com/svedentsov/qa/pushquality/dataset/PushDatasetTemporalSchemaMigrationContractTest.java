package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetTemporalSchemaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V898__Add_temporal_dataset_descriptor_and_golden_fingerprint_registry.sql"
    );

    @Test
    void addsTemporalDatasetDescriptorAndItemVersionStorage() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("ALTER TABLE push_quality_datasets")
            .contains("dataset_key VARCHAR(160)")
            .contains("current_revision BIGINT")
            .contains("latest_ready_revision BIGINT")
            .contains("lock_version BIGINT NOT NULL DEFAULT 0")
            .contains("ALTER TABLE push_quality_dataset_items")
            .contains("item_key VARCHAR(160)")
            .contains("provenance JSONB NOT NULL DEFAULT '{}'::jsonb")
            .contains("CREATE TABLE push_quality_dataset_versions")
            .contains("CREATE TABLE push_quality_dataset_item_versions")
            .contains("valid_from_revision BIGINT NOT NULL")
            .contains("valid_to_revision BIGINT")
            .contains("input_payload JSONB NOT NULL")
            .contains("oracle_payload JSONB NOT NULL")
            .contains("subject_type VARCHAR(120) NOT NULL")
            .contains("adapter_version INTEGER NOT NULL");
    }

    @Test
    void storesExactTypedSchemaBundleWithoutGenericFallback() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("input_schema_id VARCHAR(120) NOT NULL")
            .contains("input_schema_version INTEGER NOT NULL")
            .contains("input_schema_fingerprint CHAR(64) NOT NULL")
            .contains("expected_output_schema_id VARCHAR(120) NOT NULL")
            .contains("expected_output_schema_version INTEGER NOT NULL")
            .contains("expected_output_schema_fingerprint CHAR(64) NOT NULL")
            .contains("oracle_schema_id VARCHAR(120) NOT NULL")
            .contains("oracle_schema_version INTEGER NOT NULL")
            .contains("oracle_schema_fingerprint CHAR(64) NOT NULL")
            .contains("metric_set_id VARCHAR(120) NOT NULL")
            .contains("metric_set_version INTEGER NOT NULL")
            .contains("metric_set_fingerprint CHAR(64) NOT NULL")
            .doesNotContainIgnoringCase("generic json editor")
            .doesNotContainIgnoringCase("fallback");
    }

    @Test
    void makesHeldOutTargetAndFingerprintEvidenceImmutable() throws Exception {
        String migration = Files.readString(MIGRATION);
        int registryStart = migration.indexOf(
            "CREATE TABLE push_quality_golden_input_fingerprints"
        );
        int registryEnd = migration.indexOf(
            "CREATE FUNCTION guard_push_quality_dataset_held_out_target_v898"
        );
        String registry = migration.substring(registryStart, registryEnd);

        assertThat(migration)
            .contains("target_evaluator_code VARCHAR(120)")
            .contains("anchor_evaluator_version_id UUID")
            .contains("CREATE FUNCTION guard_push_quality_dataset_held_out_target_v898()")
            .contains("Dataset purpose is immutable; create a new dataset")
            .contains("Golden dataset target is immutable; create a new dataset")
            .contains("trg_push_quality_dataset_held_out_target_insert_v898")
            .contains("trg_push_quality_dataset_held_out_target_update_v898")
            .contains("trg_push_quality_golden_input_fingerprints_append_only_v898")
            .contains("reject_pushquality_append_only_mutation()");
        assertThat(registry)
            .contains("fingerprint_kind IN ('EXACT', 'NORMALIZED', 'SEMANTIC', 'TEMPLATE')")
            .contains("fingerprint CHAR(64) NOT NULL")
            .doesNotContainIgnoringCase("raw_input")
            .doesNotContainIgnoringCase("input_payload")
            .doesNotContainIgnoringCase("oracle_payload");
    }

    @Test
    void leavesReadyManifestsJobsAndUniquenessHardeningForTheirOwnPlanItems()
            throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .doesNotContain("push_quality_dataset_ready_manifests")
            .doesNotContain("push_quality_dataset_import_jobs")
            .doesNotContain("push_quality_dataset_export_jobs")
            .doesNotContain("CREATE UNIQUE INDEX");
    }
}
