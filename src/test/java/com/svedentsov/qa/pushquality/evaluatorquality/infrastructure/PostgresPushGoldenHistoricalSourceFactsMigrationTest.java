package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Executes V893 and its V894 runtime-privilege follow-up after the valid V872
 * schema. The fixture is synthetic metadata and hashes; it never creates a
 * test-data file or payload value.
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenHistoricalSourceFactsMigrationTest {
    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V893__Migrate_historical_golden_source_facts.sql"
    );
    private static final Path RUNTIME_HASH_EXECUTE_MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V894__Grant_runtime_execute_on_golden_historical_fact_hash.sql"
    );
    private static final Instant SOURCE_CREATED_AT = Instant.parse(
        "2026-09-20T10:00:00Z"
    );
    private static final Instant RECORDED_AT = SOURCE_CREATED_AT.plusSeconds(1);
    private static final String CONTENT_HASH = "a".repeat(64);
    private static final String NORMALIZED_HASH = "b".repeat(64);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("push_golden_historical_v893")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeAll
    static void migrateThroughV872() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }

        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("872")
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
    void backfillIsHashExactImmutableAndReplacesTheRuntimeOverlapReader()
        throws Exception {
        Fixture fixture = Fixture.create();
        try (Connection connection = jdbc()) {
            insertHistoricalSource(connection, fixture);
            applyV893(connection);

            assertThat(count(connection, """
                    SELECT count(*)
                      FROM public.push_quality_golden_historical_source_facts
                     WHERE source_item_id = ?
                    """, fixture.sourceItemId())).isEqualTo(1L);
            assertThat(readBoolean(connection, """
                    SELECT fact_sha256 =
                           public.push_quality_golden_historical_source_fact_hash_v893(
                               source_item_id, source_program_id, project_id,
                               source_created_at, source_recorded_at,
                               content_sha256, normalized_sha256
                           )
                      FROM public.push_quality_golden_historical_source_facts
                     WHERE source_item_id = ?
                    """, fixture.sourceItemId())).isTrue();
            assertThat(readBoolean(connection, """
                    SELECT has_table_privilege(
                        'qa_runtime',
                        'public.push_quality_golden_historical_source_facts',
                        'SELECT'
                    )
                    """)).isTrue();

            String triggerDefinition = readText(connection, """
                    SELECT pg_get_functiondef(
                        'public.validate_push_quality_golden_ds_source_v769()'::regprocedure
                    )
                    """);
            assertThat(triggerDefinition)
                .contains("push_quality_golden_historical_source_facts historical")
                .doesNotContain("push_quality_golden_source_items legacy");

            SQLException failure = assertThrows(SQLException.class, () -> update(
                connection,
                """
                UPDATE public.push_quality_golden_historical_source_facts
                   SET content_sha256 = ?
                 WHERE source_item_id = ?
                """,
                NORMALIZED_HASH,
                fixture.sourceItemId()
            ));
            assertThat(failure.getSQLState()).isEqualTo("23514");

            applyRuntimeHashExecuteMigration(connection);
            assertThat(readBoolean(connection, """
                    SELECT has_function_privilege(
                        'qa_runtime',
                        'public.push_quality_golden_historical_source_fact_hash_v893(
                            uuid, uuid, uuid, timestamp with time zone,
                            timestamp with time zone, character, character
                        )'::regprocedure,
                        'EXECUTE'
                    )
                    """)).isTrue();
        }
    }

    private static void applyV893(Connection connection) throws Exception {
        applyMigration(connection, MIGRATION);
    }

    private static void applyRuntimeHashExecuteMigration(Connection connection)
        throws Exception {
        applyMigration(connection, RUNTIME_HASH_EXECUTE_MIGRATION);
    }

    private static void applyMigration(Connection connection, Path migrationPath)
        throws Exception {
        String migration = Files.readString(migrationPath, StandardCharsets.UTF_8);
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.execute(migration);
            connection.commit();
        } catch (Exception failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    private static void insertHistoricalSource(Connection connection, Fixture fixture)
        throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET session_replication_role = replica");
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO public.push_quality_golden_source_items(
                        id, program_id, project_id, ordinal, source_key,
                        source_created_at, artifact_locator, content_sha256,
                        normalized_sha256, slice_codes, eligibility_status,
                        exclusion_reason, aggregate_revision, created_by,
                        created_at, updated_by, updated_at
                    ) VALUES (?, ?, ?, 1, ?, ?, ?, ?, ?, CAST(? AS JSONB),
                        'ELIGIBLE', NULL, 1, ?, ?, ?, ?)
                    """)) {
                insert.setObject(1, fixture.sourceItemId());
                insert.setObject(2, fixture.programId());
                insert.setObject(3, fixture.projectId());
                insert.setString(4, "historical-source-fact-v893");
                insert.setTimestamp(5, Timestamp.from(SOURCE_CREATED_AT));
                insert.setString(6, "pushquality://projects/" + fixture.projectId()
                    + "/golden/" + fixture.programId() + "/source/"
                    + fixture.sourceItemId());
                insert.setString(7, CONTENT_HASH);
                insert.setString(8, NORMALIZED_HASH);
                insert.setString(9, "[\"CONTRACT\"]");
                insert.setString(10, "v893-migration-test");
                insert.setTimestamp(11, Timestamp.from(RECORDED_AT));
                insert.setString(12, "v893-migration-test");
                insert.setTimestamp(13, Timestamp.from(RECORDED_AT));
                insert.executeUpdate();
            } finally {
                statement.execute("SET session_replication_role = origin");
            }
        }
    }

    private static long count(Connection connection, String sql, Object... bindings)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, bindings);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    private static boolean readBoolean(
        Connection connection,
        String sql,
        Object... bindings
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, bindings);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getBoolean(1);
            }
        }
    }

    private static String readText(Connection connection, String sql)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }

    private static void update(Connection connection, String sql, Object... bindings)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, bindings);
            statement.executeUpdate();
        }
    }

    private static void bind(PreparedStatement statement, Object... bindings)
        throws SQLException {
        for (int index = 0; index < bindings.length; index++) {
            statement.setObject(index + 1, bindings[index]);
        }
    }

    private static Connection jdbc() throws SQLException {
        return java.sql.DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private record Fixture(UUID sourceItemId, UUID programId, UUID projectId) {
        private static Fixture create() {
            return new Fixture(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        }
    }
}
