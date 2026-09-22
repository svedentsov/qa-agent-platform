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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proves P1 temporal, scope and Golden uniqueness constraints in PostgreSQL. */
@Tag("push-quality-postgres")
class PushDatasetTemporalIntegrityMigrationPostgresTest {
    private static final UUID PROJECT_A = UUID.randomUUID();
    private static final UUID PROJECT_B = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_temporal_integrity_v900")
        .withUsername("qa")
        .withPassword("qa");
    private static UUID anchorVersionId;
    private static String evaluatorCode;

    @BeforeAll
    static void migrateThroughV900() throws Exception {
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
            .target("900")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES
                    ('%s', 'Temporal integrity A', 'test'),
                    ('%s', 'Temporal integrity B', 'test')
                """.formatted(PROJECT_A, PROJECT_B));
            try (ResultSet result = statement.executeQuery("""
                SELECT id, evaluator_code
                  FROM push_evaluator_template_versions
                 ORDER BY evaluator_code, version_number, id
                 LIMIT 1
                """)) {
                assertThat(result.next()).isTrue();
                anchorVersionId = (UUID) result.getObject("id");
                evaluatorCode = result.getString("evaluator_code");
            }
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void appliesFullIntegrityMigrationAndProjectScopedForeignKeys() throws Exception {
        UUID foreignDatasetId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '900' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM pg_constraint
                 WHERE conname IN (
                     'ex_push_quality_dataset_version_interval_v900',
                     'ex_push_quality_dataset_item_version_interval_v900',
                     'fk_push_quality_dataset_import_row_job_scope_v900',
                     'fk_push_quality_dataset_export_artifact_job_scope_v900'
                 )
                """)).isEqualTo(4L);
            statement.executeUpdate(regressionDatasetInsert(
                PROJECT_B, foreignDatasetId, "foreign"
            ));
            assertThatThrownBy(() -> statement.executeUpdate(importJobInsert(
                UUID.randomUUID(), PROJECT_A, foreignDatasetId
            ))).isInstanceOf(SQLException.class);
        }
    }

    @Test
    void rejectsOverlappingOrSecondOpenDescriptorAndItemIntervals()
            throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(regressionDatasetInsert(PROJECT_A, datasetId, "interval"));
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 1, 1, 3L
            ));
            assertThatThrownBy(() -> statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 2, 2, 4L
            ))).isInstanceOf(SQLException.class);
            statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 3, 3, null
            ));
            assertThatThrownBy(() -> statement.executeUpdate(descriptorVersionInsert(
                UUID.randomUUID(), datasetId, 4, 4, null
            ))).isInstanceOf(SQLException.class);

            statement.executeUpdate(itemInsert(PROJECT_A, datasetId, itemId, "interval-item"));
            statement.executeUpdate(itemVersionInsert(
                UUID.randomUUID(), datasetId, itemId, 1, 1, 3L
            ));
            assertThatThrownBy(() -> statement.executeUpdate(itemVersionInsert(
                UUID.randomUUID(), datasetId, itemId, 2, 2, 4L
            ))).isInstanceOf(SQLException.class);
            statement.executeUpdate(itemVersionInsert(
                UUID.randomUUID(), datasetId, itemId, 3, 3, null
            ));
            assertThatThrownBy(() -> statement.executeUpdate(itemVersionInsert(
                UUID.randomUUID(), datasetId, itemId, 4, 4, null
            ))).isInstanceOf(SQLException.class);
        }
    }

    @Test
    void rejectsDuplicateGoldenTargetAndFingerprintWithinProject()
            throws Exception {
        UUID heldOutId = UUID.randomUUID();
        UUID firstItemId = UUID.randomUUID();
        UUID secondItemId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(heldOutDatasetInsert(heldOutId, "golden-first"));
            assertThatThrownBy(() -> statement.executeUpdate(
                heldOutDatasetInsert(UUID.randomUUID(), "golden-duplicate")
            )).isInstanceOf(SQLException.class);

            statement.executeUpdate(itemInsert(
                PROJECT_A, heldOutId, firstItemId, "golden-first-item"
            ));
            statement.executeUpdate(itemInsert(
                PROJECT_A, heldOutId, secondItemId, "golden-second-item"
            ));
            statement.executeUpdate(fingerprintInsert(
                UUID.randomUUID(), heldOutId, firstItemId
            ));
            assertThatThrownBy(() -> statement.executeUpdate(fingerprintInsert(
                UUID.randomUUID(), heldOutId, secondItemId
            ))).isInstanceOf(SQLException.class);
        }
    }

    private static String regressionDatasetInsert(
            UUID projectId, UUID datasetId, String suffix
    ) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Regression %s', '', 'REGRESSION', 'ACTIVE', 1,
                'regression-%s', 1, 0,
                'test', now(), 'test', now()
            )
            """.formatted(datasetId, projectId, suffix, suffix);
    }

    private static String heldOutDatasetInsert(UUID datasetId, String suffix) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, target_evaluator_code,
                anchor_evaluator_version_id, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Held out %s', '', 'HELD_OUT', 'ACTIVE', 1,
                'held-out-%s', 1, '%s', '%s', 0,
                'test', now(), 'test', now()
            )
            """.formatted(
            datasetId, PROJECT_A, suffix, suffix, evaluatorCode, anchorVersionId
        );
    }

    private static String descriptorVersionInsert(
            UUID versionId,
            UUID datasetId,
            long revision,
            long validFrom,
            Long validTo
    ) {
        String validToSql = validTo == null ? "NULL" : Long.toString(validTo);
        return """
            INSERT INTO push_quality_dataset_versions(
                id, project_id, dataset_id, revision,
                valid_from_revision, valid_to_revision,
                name, description, purpose, status, subject_type, adapter_version,
                input_schema_id, input_schema_version, input_schema_fingerprint,
                expected_output_schema_id, expected_output_schema_version,
                expected_output_schema_fingerprint,
                oracle_schema_id, oracle_schema_version, oracle_schema_fingerprint,
                metric_set_id, metric_set_version, metric_set_fingerprint,
                review_policy, coverage_policy, metadata,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', %d,
                %d, %s,
                'descriptor', '', 'REGRESSION', 'DRAFT',
                'PUSH_MESSAGE_EVALUATOR', 1,
                'input', 1, repeat('a', 64),
                'expected', 1, repeat('b', 64),
                'oracle', 1, repeat('c', 64),
                'metrics', 1, repeat('d', 64),
                '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                'CREATE', '', 'test', now()
            )
            """.formatted(
            versionId, PROJECT_A, datasetId, revision, validFrom, validToSql
        );
    }

    private static String itemInsert(
            UUID projectId, UUID datasetId, UUID itemId, String itemKey
    ) {
        return """
            INSERT INTO push_quality_dataset_items(
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at, item_key
            ) VALUES (
                '%s', '%s', '%s', '%s', 'title', 'body',
                'ru', 'android', 'schema', 'PASS',
                '{}'::jsonb, 'LABELED', 'ACTIVE', 1,
                'test', now(), 'test', now(), '%s'
            )
            """.formatted(itemId, projectId, datasetId, itemKey, itemKey);
    }

    private static String itemVersionInsert(
            UUID versionId,
            UUID datasetId,
            UUID itemId,
            long revision,
            long validFrom,
            Long validTo
    ) {
        String validToSql = validTo == null ? "NULL" : Long.toString(validTo);
        return """
            INSERT INTO push_quality_dataset_item_versions(
                id, project_id, dataset_id, item_id, revision,
                valid_from_revision, valid_to_revision,
                input_payload, oracle_payload, metadata,
                label_status, review_state, adjudication_state, lifecycle,
                source_type, input_sha256, oracle_sha256, normalized_search_text,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s', %d,
                %d, %s,
                jsonb_build_object('title', 'synthetic'),
                jsonb_build_object('overallVerdict', 'PASS'),
                '{}'::jsonb,
                'LABELED', 'PENDING', 'PENDING', 'ACTIVE',
                'MANUAL', repeat('e', 64), repeat('f', 64), 'synthetic',
                'CREATE', '', 'test', now()
            )
            """.formatted(
            versionId, PROJECT_A, datasetId, itemId, revision, validFrom, validToSql
        );
    }

    private static String fingerprintInsert(
            UUID fingerprintId, UUID datasetId, UUID itemId
    ) {
        return """
            INSERT INTO push_quality_golden_input_fingerprints(
                id, project_id, dataset_id, item_id,
                target_evaluator_code, anchor_evaluator_version_id,
                fingerprint_kind, fingerprint, source_type, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', '%s',
                '%s', '%s',
                'EXACT', repeat('1', 64), 'SCHEMA', 'test', now()
            )
            """.formatted(
            fingerprintId, PROJECT_A, datasetId, itemId,
            evaluatorCode, anchorVersionId
        );
    }

    private static String importJobInsert(
            UUID jobId, UUID projectId, UUID datasetId
    ) {
        return """
            INSERT INTO push_quality_dataset_import_jobs(
                id, project_id, dataset_id, base_revision, source_format,
                source_sha256, source_size_bytes, parser_contract_version,
                request_fingerprint, idempotency_key_hash, status,
                retention_expires_at, created_by, created_at, updated_at
            ) VALUES (
                '%s', '%s', '%s', 1, 'CSV',
                repeat('2', 64), 1, 'push-dataset-csv-v1',
                repeat('3', 64), repeat('4', 64), 'PENDING',
                now() + INTERVAL '1 hour', 'test', now(), now()
            )
            """.formatted(jobId, projectId, datasetId);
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
