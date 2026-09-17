package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushQualityPerEvaluatorGoldenV769DriftUpgradePostgresTest {

    private static final String PGVECTOR_IMAGE =
        "pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
            + "52983d8789179f0fb";

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse(PGVECTOR_IMAGE)
                .asCompatibleSubstituteFor("postgres")
        )
            .withDatabaseName("push_golden_v769_drift_upgrade")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void startPostgres() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void upgradesWhenLateV761LegacyReleaseObjectsAreAbsent()
        throws Exception {
        Flyway throughV768 = flyway("768");
        PushQualityMigrationTestSupport.migrateAllPending(throughV768);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            removeLateV761ReleaseObjects(statement);
            assertThat(regclass(statement,
                "push_quality_golden_release_candidates")).isNull();
            assertThat(genericReleaseGuardCount(statement)).isZero();
        }

        Flyway throughV769 = flyway("769");
        assertThat(PushQualityMigrationTestSupport.migrateAllPending(
            throughV769
        )).isEqualTo(1);
        throughV769.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(throughV769);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(latestSuccessfulVersion(statement)).isEqualTo("769");
            assertThat(regclass(statement,
                "push_quality_golden_datasets")).isEqualTo(
                    "push_quality_golden_datasets"
                );
            assertThat(regclass(statement,
                "push_quality_golden_dataset_release_candidates")).isEqualTo(
                    "push_quality_golden_dataset_release_candidates"
                );
            assertThat(regclass(statement,
                "push_quality_golden_release_candidates")).isNull();
            assertThat(genericReleaseGuardCount(statement)).isEqualTo(4);
            assertThat(legacyReleaseGuardCount(statement)).isZero();
            assertThat(releaseGuardDefinition(statement)).contains(
                "to_regclass",
                "push_quality_golden_dataset_release_candidates"
            );
        }
    }

    private static Flyway flyway(String target) {
        return Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .target(target)
            .load();
    }

    private static void removeLateV761ReleaseObjects(Statement statement)
        throws SQLException {
        statement.execute("""
            DROP TRIGGER IF EXISTS
                trg_push_quality_golden_release_dataset_v761
                ON push_quality_datasets;
            DROP TRIGGER IF EXISTS
                trg_push_quality_golden_release_dataset_item_v761
                ON push_quality_dataset_items;
            DROP TRIGGER IF EXISTS
                trg_push_quality_golden_release_revision_v761
                ON push_quality_dataset_revisions;
            DROP TRIGGER IF EXISTS
                trg_push_quality_golden_release_revision_item_v761
                ON push_quality_dataset_revision_items;
            DROP TABLE IF EXISTS
                push_quality_golden_release_decisions CASCADE;
            DROP TABLE IF EXISTS
                push_quality_golden_release_candidates CASCADE;
            DROP FUNCTION IF EXISTS
                guard_push_quality_golden_release_dataset_v761();
            """);
    }

    private static String regclass(Statement statement, String relation)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(
            "SELECT to_regclass('public." + relation + "')::TEXT"
        )) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static int genericReleaseGuardCount(Statement statement)
        throws SQLException {
        return integer(statement, """
            SELECT count(*)::INTEGER
              FROM pg_trigger trigger
              JOIN pg_class relation ON relation.oid = trigger.tgrelid
              JOIN pg_namespace namespace
                ON namespace.oid = relation.relnamespace
             WHERE namespace.nspname = 'public'
               AND NOT trigger.tgisinternal
               AND trigger.tgname IN (
                   'trg_push_quality_golden_release_dataset_v761',
                   'trg_push_quality_golden_release_dataset_item_v761',
                   'trg_push_quality_golden_release_revision_v761',
                   'trg_push_quality_golden_release_revision_item_v761'
               )
            """);
    }

    private static int legacyReleaseGuardCount(Statement statement)
        throws SQLException {
        return integer(statement, """
            SELECT count(*)::INTEGER
              FROM pg_trigger trigger
             WHERE NOT trigger.tgisinternal
               AND trigger.tgname =
                   'trg_push_quality_golden_legacy_release_v769'
            """);
    }

    private static int integer(Statement statement, String sql)
        throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static String latestSuccessfulVersion(Statement statement)
        throws SQLException {
        try (ResultSet result = statement.executeQuery("""
            SELECT version
              FROM flyway_schema_history
             WHERE success
             ORDER BY installed_rank DESC
             LIMIT 1
            """)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static String releaseGuardDefinition(Statement statement)
        throws SQLException {
        try (ResultSet result = statement.executeQuery("""
            SELECT pg_get_functiondef(procedure.oid)
              FROM pg_proc procedure
              JOIN pg_namespace namespace
                ON namespace.oid = procedure.pronamespace
             WHERE namespace.nspname = 'public'
               AND procedure.proname =
                   'guard_push_quality_golden_release_dataset_v761'
            """)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
