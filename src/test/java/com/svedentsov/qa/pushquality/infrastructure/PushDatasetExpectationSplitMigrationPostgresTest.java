package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V864 keeps immutable multi-expectation history and normalizes the active head. */
@Tag("push-quality-postgres")
class PushDatasetExpectationSplitMigrationPostgresTest {
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID DATASET = UUID.randomUUID();
    private static final UUID ITEM = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
        .withDatabaseName("qa_dataset_expectation_split")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        var throughV863 = Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration")
            .target("863")
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV863);
        seedLegacyRow();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void splitsActiveLegacyRowWithoutRewritingItsHistoricalOracle() throws Exception {
        var head = Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration")
            .target("864")
            .load();
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(head)).isEqualTo(1);

        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            try (ResultSet rows = statement.executeQuery("""
                SELECT lifecycle,
                       count(*) AS item_count,
                       min((SELECT count(*) FROM jsonb_each(evaluator_expectations))) AS min_expectations,
                       max((SELECT count(*) FROM jsonb_each(evaluator_expectations))) AS max_expectations
                  FROM push_quality_dataset_items
                 WHERE project_id = '%s' AND dataset_id = '%s'
                 GROUP BY lifecycle
                 ORDER BY lifecycle
                """.formatted(PROJECT, DATASET))) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("lifecycle")).isEqualTo("ACTIVE");
                assertThat(rows.getInt("item_count")).isEqualTo(2);
                assertThat(rows.getInt("min_expectations")).isEqualTo(1);
                assertThat(rows.getInt("max_expectations")).isEqualTo(1);
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("lifecycle")).isEqualTo("ARCHIVED");
                assertThat(rows.getInt("item_count")).isEqualTo(1);
                assertThat(rows.getInt("min_expectations")).isEqualTo(2);
                assertThat(rows.getInt("max_expectations")).isEqualTo(2);
                assertThat(rows.next()).isFalse();
            }
            try (ResultSet rows = statement.executeQuery("""
                SELECT item_name, overall_verdict, evaluator_expectations::text
                  FROM push_quality_dataset_items
                 WHERE project_id = '%s' AND dataset_id = '%s' AND lifecycle = 'ACTIVE'
                 ORDER BY item_name
                """.formatted(PROJECT, DATASET))) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("item_name")).isEqualTo("Legacy value · CHECK_ALPHA");
                assertThat(rows.getString("overall_verdict")).isEqualTo("PASS");
                assertThat(rows.getString("evaluator_expectations")).contains("CHECK_ALPHA");
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("item_name")).isEqualTo("Legacy value · CHECK_BETA");
                assertThat(rows.getString("overall_verdict")).isEqualTo("BLOCK");
                assertThat(rows.getString("evaluator_expectations")).contains("CHECK_BETA");
                assertThat(rows.next()).isFalse();
            }
            try (ResultSet rows = statement.executeQuery("""
                SELECT lifecycle, evaluator_expectations::text
                  FROM push_quality_dataset_items WHERE id = '%s'
                """.formatted(ITEM))) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("lifecycle")).isEqualTo("ARCHIVED");
                assertThat(rows.getString("evaluator_expectations")).contains("CHECK_ALPHA", "CHECK_BETA");
            }
        }

        PushQualityMigrationTestSupport.assertRepeatIsNoOp(head);
    }

    private static void seedLegacyRow() throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO test_case_projects(id, name, created_by) VALUES "
                + "('%s', 'Expectation migration', 'migration-test')".formatted(PROJECT));
            statement.execute("""
                INSERT INTO push_quality_datasets(
                    id, project_id, name, description, purpose, status, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'Legacy expectation dataset', 'migration fixture',
                    'CALIBRATION', 'ACTIVE', 1, 'migration-test', '%s',
                    'migration-test', '%s'
                )
                """.formatted(DATASET, PROJECT, Instant.now(), Instant.now()));
            // The fixture intentionally represents pre-V863 data.  The
            // production migration itself never disables this guard.
            statement.execute("ALTER TABLE push_quality_dataset_items DISABLE TRIGGER "
                + "trg_push_quality_dataset_item_single_evaluator_expectation_v863");
            statement.execute("""
                INSERT INTO push_quality_dataset_items(
                    id, project_id, dataset_id, item_name, push_title, push_body,
                    locale, platform, campaign_type, overall_verdict,
                    evaluator_expectations, label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'Legacy value', 'Title', 'Body',
                    'ru-RU', 'ALL', 'UNSPECIFIED', 'PASS',
                    '{"CHECK_ALPHA":{"decision":"PASS","findingCodes":[]},"CHECK_BETA":{"decision":"BLOCK","findingCodes":[]}}'::jsonb,
                    'ADJUDICATED', 'ACTIVE', 1, 'migration-test', '%s',
                    'migration-test', '%s'
                )
                """.formatted(ITEM, PROJECT, DATASET, Instant.now(), Instant.now()));
            statement.execute("ALTER TABLE push_quality_dataset_items ENABLE TRIGGER "
                + "trg_push_quality_dataset_item_single_evaluator_expectation_v863");
        }
    }

    private static Connection jdbc() throws Exception {
        return java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
