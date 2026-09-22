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

/** Applies the full migration lineage and exercises only synthetic schema facts. */
@Tag("push-quality-postgres")
class PushDatasetTemporalSchemaMigrationPostgresTest {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_temporal_schema_v898")
        .withUsername("qa")
        .withPassword("qa");
    private static UUID anchorVersionId;
    private static String evaluatorCode;

    @BeforeAll
    static void migrateThroughV898() throws Exception {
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
            .target("898")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Temporal dataset schema', 'test')
                """.formatted(PROJECT_ID));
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
    void fullMigrationCreatesOnlyTheP1FoundationRelations() throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '898' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_quality_dataset_versions',
                       'push_quality_dataset_item_versions',
                       'push_quality_golden_input_fingerprints'
                   )
                """)).isEqualTo(3L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'push_quality_datasets'
                   AND column_name IN (
                       'dataset_key', 'current_revision', 'latest_ready_revision',
                       'target_evaluator_code', 'anchor_evaluator_version_id',
                       'lock_version'
                   )
                """)).isEqualTo(6L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'push_quality_dataset_versions'
                   AND column_name IN (
                       'subject_type', 'adapter_version',
                       'input_schema_fingerprint',
                       'expected_output_schema_fingerprint',
                       'oracle_schema_fingerprint',
                       'metric_set_fingerprint'
                   )
                """)).isEqualTo(6L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_name IN (
                       'push_quality_dataset_ready_manifests',
                       'push_quality_dataset_import_jobs',
                       'push_quality_dataset_export_jobs'
                   )
                """)).isZero();
        }
    }

    @Test
    void rejectsTargetlessOrRetargetedHeldOutDatasets() throws Exception {
        UUID targetlessId = UUID.randomUUID();
        UUID heldOutId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate(datasetInsert(
                targetlessId, null, null
            ))).isInstanceOf(SQLException.class)
                .hasMessageContaining(
                    "HELD_OUT dataset requires one exact target evaluator and anchor"
                );

            assertThat(statement.executeUpdate(datasetInsert(
                heldOutId, evaluatorCode, anchorVersionId
            ))).isOne();
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_datasets
                   SET target_evaluator_code = 'OTHER_EVALUATOR'
                 WHERE id = '%s'
                """.formatted(heldOutId))).isInstanceOf(SQLException.class)
                .hasMessageContaining(
                    "Golden dataset target is immutable; create a new dataset"
                );
        }
    }

    @Test
    void keepsGoldenFingerprintRegistryAppendOnly() throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID fingerprintId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId, evaluatorCode, anchorVersionId));
            statement.executeUpdate("""
                INSERT INTO push_quality_dataset_items(
                    id, project_id, dataset_id, item_name, push_title, push_body,
                    locale, platform, campaign_type, overall_verdict,
                    evaluator_expectations, label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at, item_key
                ) VALUES (
                    '%s', '%s', '%s', 'schema-item', 'title', 'body',
                    'ru', 'android', 'schema-test', 'PASS',
                    '{}'::jsonb, 'LABELED', 'ACTIVE', 1,
                    'test', now(), 'test', now(), 'schema-item'
                )
                """.formatted(itemId, PROJECT_ID, datasetId));
            statement.executeUpdate("""
                INSERT INTO push_quality_golden_input_fingerprints(
                    id, project_id, dataset_id, item_id,
                    target_evaluator_code, anchor_evaluator_version_id,
                    fingerprint_kind, fingerprint, source_type,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s',
                    'EXACT', repeat('a', 64), 'SCHEMA_TEST',
                    'test', now()
                )
                """.formatted(
                fingerprintId, PROJECT_ID, datasetId, itemId,
                evaluatorCode, anchorVersionId
            ));

            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_golden_input_fingerprints
                   SET fingerprint = repeat('b', 64)
                 WHERE id = '%s'
                """.formatted(fingerprintId))).isInstanceOf(SQLException.class);
        }
    }

    private static String datasetInsert(
            UUID datasetId,
            String targetEvaluatorCode,
            UUID targetAnchorVersionId
    ) {
        String targetCode = targetEvaluatorCode == null
            ? "NULL"
            : "'%s'".formatted(targetEvaluatorCode);
        String anchor = targetAnchorVersionId == null
            ? "NULL"
            : "'%s'".formatted(targetAnchorVersionId);
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, target_evaluator_code,
                anchor_evaluator_version_id, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Temporal held-out %s', '', 'HELD_OUT', 'ACTIVE', 1,
                'temporal-%s', 1, %s, %s, 0,
                'test', now(), 'test', now()
            )
            """.formatted(
            datasetId, PROJECT_ID, datasetId, datasetId, targetCode, anchor
        );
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
