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
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/** Applies V896 over the real migration lineage, without creating Golden data. */
@Tag("push-quality-postgres")
class PushGoldenPipelineStageStateFullSchemaMigrationPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("golden_stage_state_full_schema_v892")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeAll
    static void migrateThroughV896() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .locations("classpath:db/migration")
            .target("896")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void fullPlatformSchemaContainsOnlyTheNativeFencedStageRelations() throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version='892' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version='895' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version='896' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema='public'
                   AND table_name='push_quality_golden_pipeline_stage_events'
                   AND column_name IN ('project_id','attempt_revision','fence_generation')
                """)).isEqualTo(3L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.triggers
                 WHERE event_object_schema='public'
                   AND event_object_table IN (
                       'push_quality_golden_pipeline_import_bindings',
                       'push_quality_golden_pipeline_source_bindings',
                       'push_quality_golden_pipeline_stage_attempts',
                       'push_quality_golden_pipeline_stage_events'
                   )
                """)).isGreaterThanOrEqualTo(4L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema='public'
                   AND table_name IN (
                       'push_quality_golden_pipeline_import_bindings',
                       'push_quality_golden_pipeline_source_bindings',
                       'push_quality_golden_pipeline_stage_attempts',
                       'push_quality_golden_pipeline_stage_events'
                   )
                """)).isEqualTo(4L);
        }
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static long count(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
