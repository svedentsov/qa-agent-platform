package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetReadyAndTransferSchemaMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V899__Add_dataset_ready_manifest_and_transfer_job_staging.sql"
    );

    @Test
    void createsNormalizedReadyManifestHeaderAndEntryStorage() throws Exception {
        String migration = Files.readString(MIGRATION);
        int manifestStart = migration.indexOf(
            "CREATE TABLE push_quality_dataset_ready_manifests"
        );
        int importJobsStart = migration.indexOf(
            "CREATE TABLE push_quality_dataset_import_jobs"
        );
        String manifest = migration.substring(manifestStart, importJobsStart);

        assertThat(migration)
            .contains("CREATE TABLE push_quality_dataset_ready_manifests")
            .contains("CREATE TABLE push_quality_dataset_ready_manifest_items")
            .contains("uq_push_quality_dataset_ready_manifest_revision_v899")
            .contains("manifest_contract_version = 'push-dataset-ready-manifest-v1'")
            .contains("canonicalizer_version =")
            .contains("'push-evaluator-quality-canonical-json-v1'")
            .contains("hash_algorithm = 'SHA-256'")
            .contains("target_evaluator_code VARCHAR(120)")
            .contains("anchor_evaluator_version_id UUID");
        assertThat(manifest)
            .contains("item_version_id UUID NOT NULL")
            .contains("coverage_slice_fingerprint CHAR(64) NOT NULL")
            .doesNotContainIgnoringCase("input_payload")
            .doesNotContainIgnoringCase("oracle_payload")
            .doesNotContainIgnoringCase("items JSONB");
    }

    @Test
    void keepsRawTransferValuesInPostgresqlStagingOrArtifactsNotJobMetadata()
            throws Exception {
        String migration = Files.readString(MIGRATION);
        String importJobs = tableBlock(
            migration,
            "CREATE TABLE push_quality_dataset_import_jobs",
            "CREATE TABLE push_quality_dataset_import_staging_sources"
        );
        String exportJobs = tableBlock(
            migration,
            "CREATE TABLE push_quality_dataset_export_jobs",
            "CREATE TABLE push_quality_dataset_export_artifacts"
        );

        assertThat(migration)
            .contains("CREATE TABLE push_quality_dataset_import_staging_sources")
            .contains("CREATE TABLE push_quality_dataset_import_rows")
            .contains("CREATE TABLE push_quality_dataset_export_artifacts")
            .contains("payload BYTEA NOT NULL")
            .contains("source_format = 'CSV'")
            .contains("source_size_bytes BETWEEN 1 AND 10485760")
            .contains("source_row_number BETWEEN 1 AND 100000")
            .contains("export_format IN ('CSV', 'JSON')")
            .contains("expires_at <= created_at + INTERVAL '24 hours'");
        assertThat(importJobs)
            .doesNotContainIgnoringCase("payload")
            .doesNotContainIgnoringCase("raw_record");
        assertThat(exportJobs)
            .doesNotContainIgnoringCase("payload");
    }

    @Test
    void doesNotCreateWorkersOrFutureQualityRunStoragePrematurely() throws Exception {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
            .doesNotContain("CREATE FUNCTION")
            .doesNotContain("CREATE TRIGGER")
            .doesNotContain("CREATE INDEX")
            .doesNotContainIgnoringCase("worker implementation")
            .doesNotContain("push_quality_dataset_future_quality_runs");
    }

    private static String tableBlock(String migration, String start, String end) {
        return migration.substring(migration.indexOf(start), migration.indexOf(end));
    }
}
