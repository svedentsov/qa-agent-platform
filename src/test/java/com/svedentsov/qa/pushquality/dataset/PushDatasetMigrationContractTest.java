package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetMigrationContractTest {

    @Test
    void createsProjectScopedDatasetsFrozenPredictionsAndNoTransferSurface() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V613__Create_push_quality_datasets.sql"
        ));

        assertThat(migration)
            .contains("push_quality_datasets")
            .contains("project_id UUID NOT NULL REFERENCES test_case_projects(id)")
            .contains("push_quality_dataset_items")
            .contains("push_quality_dataset_quality_runs")
            .contains("PREDICTIONS_FROZEN")
            .contains("push_quality_dataset_predictions")
            .doesNotContainIgnoringCase("import_job")
            .doesNotContainIgnoringCase("export_job");
    }

    @Test
    void createsImmutableDatasetRunSnapshotsAndRestrictsRuntimeMutation() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V614__Create_push_quality_dataset_test_runs.sql"
        ));

        assertThat(migration)
            .contains("push_quality_dataset_revisions")
            .contains("push_quality_dataset_revision_items")
            .contains("oracle_snapshot JSONB NOT NULL")
            .contains("quality JSONB")
            .contains("trg_push_quality_dataset_revisions_append_only")
            .contains("trg_push_quality_dataset_revision_items_append_only")
            .contains("Push Quality dataset run plan is immutable")
            .contains("Push Quality dataset run item snapshot is immutable")
            .contains("REVOKE UPDATE ON TABLE")
            .doesNotContainIgnoringCase("import_job")
            .doesNotContainIgnoringCase("export_job");
    }
}
