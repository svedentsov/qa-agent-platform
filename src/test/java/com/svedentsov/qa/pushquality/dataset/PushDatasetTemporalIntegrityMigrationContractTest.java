package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetTemporalIntegrityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V900__Harden_temporal_dataset_integrity_and_indexes.sql"
    );

    @Test
    void hardensTemporalRowsWithNonOverlapAndOneOpenVersion() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("CREATE EXTENSION IF NOT EXISTS btree_gist")
            .contains("ex_push_quality_dataset_version_interval_v900")
            .contains("ex_push_quality_dataset_item_version_interval_v900")
            .contains("int8range(valid_from_revision, valid_to_revision, '[)')")
            .contains("uq_push_quality_dataset_version_open_v900")
            .contains("uq_push_quality_dataset_item_version_open_v900")
            .contains("WHERE valid_to_revision IS NULL");
    }

    @Test
    void connectsEveryNewChildToItsExactProjectAndDatasetScope() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("fk_push_quality_dataset_version_project_dataset_v900")
            .contains("fk_push_quality_dataset_item_version_item_scope_v900")
            .contains("fk_push_quality_dataset_ready_manifest_version_scope_v900")
            .contains("fk_push_quality_dataset_ready_manifest_item_manifest_scope_v900")
            .contains("fk_push_quality_golden_input_fingerprint_item_scope_v900")
            .contains("fk_push_quality_dataset_import_source_job_scope_v900")
            .contains("fk_push_quality_dataset_import_row_job_scope_v900")
            .contains("fk_push_quality_dataset_export_artifact_job_scope_v900")
            .contains("REFERENCES push_quality_datasets(id, project_id)")
            .contains("REFERENCES push_quality_dataset_items(id, project_id, dataset_id)");
    }

    @Test
    void addsNormalizedAndGoldenUniquenessAlongWithOperationalIndexes()
            throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .contains("uq_push_quality_dataset_key_normalized_v900")
            .contains("lower(dataset_key)")
            .contains("uq_push_quality_dataset_item_key_normalized_v900")
            .contains("lower(item_key)")
            .contains("uq_push_quality_dataset_held_out_target_v900")
            .contains("uq_push_quality_golden_input_fingerprint_v900")
            .contains("project_id, fingerprint_kind, fingerprint")
            .contains("ix_push_quality_dataset_import_job_claim_v900")
            .contains("ix_push_quality_dataset_export_job_claim_v900");
    }

    @Test
    void doesNotIntroduceAllocatorRepositoriesOrWorkerCode() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .doesNotContain("CREATE FUNCTION")
            .doesNotContain("CREATE TRIGGER")
            .doesNotContainIgnoringCase("allocator")
            .doesNotContainIgnoringCase("worker implementation");
    }
}
