package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Applies V899 over the full lineage without creating any filesystem fixture. */
@Tag("push-quality-postgres")
class PushDatasetReadyAndTransferSchemaMigrationPostgresTest {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_ready_transfer_schema_v899")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeAll
    static void migrateThroughV899() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("899")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Ready and transfer schema', 'test')
                """.formatted(PROJECT_ID));
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void fullMigrationCreatesManifestAndTransferFoundationOnly() throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '899' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_quality_dataset_ready_manifests',
                       'push_quality_dataset_ready_manifest_items',
                       'push_quality_dataset_import_jobs',
                       'push_quality_dataset_import_staging_sources',
                       'push_quality_dataset_import_rows',
                       'push_quality_dataset_export_jobs',
                       'push_quality_dataset_export_artifacts'
                   )
                """)).isEqualTo(7L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_quality_dataset_import_jobs',
                       'push_quality_dataset_export_jobs'
                   )
                   AND column_name = 'payload'
                """)).isZero();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_quality_dataset_import_staging_sources',
                       'push_quality_dataset_export_artifacts'
                   )
                   AND column_name = 'payload'
                """)).isEqualTo(2L);
        }
    }

    @Test
    void retainsSyntheticTransferBytesOnlyInPostgresqlStorageRelations()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        UUID exportJobId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(regressionDatasetInsert(datasetId));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_import_jobs(
                    id, project_id, dataset_id, base_revision, source_format,
                    source_sha256, source_size_bytes, parser_contract_version,
                    request_fingerprint, idempotency_key_hash, status,
                    retention_expires_at, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'CSV',
                    encode(digest(convert_to('header\\nvalue', 'UTF8'), 'sha256'), 'hex'),
                    octet_length(convert_to('header\\nvalue', 'UTF8')),
                    'push-dataset-csv-v1',
                    repeat('a', 64), repeat('b', 64), 'PENDING',
                    now() + INTERVAL '1 hour', 'test', now(), now()
                )
                """.formatted(importJobId, PROJECT_ID, datasetId));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_import_staging_sources(
                    id, import_job_id, project_id, dataset_id, payload,
                    content_sha256, content_length, created_at, expires_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', convert_to('header\\nvalue', 'UTF8'),
                    encode(digest(convert_to('header\\nvalue', 'UTF8'), 'sha256'), 'hex'),
                    octet_length(convert_to('header\\nvalue', 'UTF8')),
                    now(), now() + INTERVAL '1 hour'
                )
                """.formatted(
                UUID.randomUUID(), importJobId, PROJECT_ID, datasetId
            ));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_import_rows(
                    id, import_job_id, project_id, dataset_id, source_row_number,
                    raw_record, raw_record_sha256, validation_status, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 1,
                    jsonb_build_array('value'), repeat('c', 64), 'STAGED', now()
                )
                """.formatted(
                UUID.randomUUID(), importJobId, PROJECT_ID, datasetId
            ));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_export_jobs(
                    id, project_id, dataset_id, resolved_revision, export_format,
                    query_fingerprint, request_fingerprint, idempotency_key_hash,
                    status, retention_expires_at, created_by, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 'CSV',
                    repeat('d', 64), repeat('e', 64), repeat('f', 64),
                    'PENDING', now() + INTERVAL '1 hour', 'test', now(), now()
                )
                """.formatted(exportJobId, PROJECT_ID, datasetId));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_export_artifacts(
                    id, export_job_id, project_id, dataset_id, export_format, payload,
                    content_sha256, content_length, created_at, expires_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'CSV', convert_to('result', 'UTF8'),
                    encode(digest(convert_to('result', 'UTF8'), 'sha256'), 'hex'),
                    octet_length(convert_to('result', 'UTF8')),
                    now(), now() + INTERVAL '1 hour'
                )
                """.formatted(
                UUID.randomUUID(), exportJobId, PROJECT_ID, datasetId
            ));

            assertThat(count(connection, """
                SELECT count(*)
                  FROM push_quality_dataset_import_staging_sources
                 WHERE import_job_id = '%s'
                """.formatted(importJobId))).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM push_quality_dataset_import_rows
                 WHERE import_job_id = '%s'
                """.formatted(importJobId))).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM push_quality_dataset_export_artifacts
                 WHERE export_job_id = '%s'
                """.formatted(exportJobId))).isOne();
        }
    }

    private static String regressionDatasetInsert(UUID datasetId) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Temporal regression %s', '', 'REGRESSION', 'ACTIVE', 1,
                'regression-%s', 1, 0,
                'test', now(), 'test', now()
            )
            """.formatted(datasetId, PROJECT_ID, datasetId, datasetId);
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
