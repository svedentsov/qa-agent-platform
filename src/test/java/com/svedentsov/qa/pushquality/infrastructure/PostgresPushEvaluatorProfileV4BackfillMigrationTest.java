package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorProfileV4BackfillMigrationTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_v4_backfill")
                    .withUsername("qa")
                    .withPassword("qa");

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE TABLE test_case_projects (id UUID PRIMARY KEY)");
            statement.execute("""
                    CREATE TABLE push_evaluation_profiles (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        version BIGINT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_profile_v3_publication_snapshots (
                        project_id UUID NOT NULL,
                        profile_id UUID NOT NULL,
                        snapshot_version VARCHAR(100) NOT NULL,
                        publication_snapshot_json JSONB NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE OR REPLACE FUNCTION reject_pushquality_append_only_mutation()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'append-only' USING ERRCODE = '23514';
                    END $$
                    """);
            apply(connection, "V555__Create_push_evaluator_profile_v4_publications.sql");
        }
    }

    @BeforeEach
    void reset() throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("TRUNCATE push_evaluator_profile_v4_publications");
            statement.execute("TRUNCATE push_profile_v3_publication_snapshots");
            statement.execute("TRUNCATE push_evaluation_profiles, test_case_projects CASCADE");
            statement.execute("INSERT INTO test_case_projects VALUES ('" + PROJECT_ID + "')");
            statement.execute("INSERT INTO push_evaluation_profiles VALUES ('" + PROFILE_ID
                    + "', '" + PROJECT_ID + "', 7)");
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void backfillsExactV3BindingsOnceAndSkipsSnapshotV1() throws Exception {
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO push_profile_v3_publication_snapshots
                    VALUES ('20000000-0000-0000-0000-000000000001',
                            '20000000-0000-0000-0000-000000000002',
                            'push-profile-v3-publication-snapshot-v3',
                            '{"resolvedEvaluators":[{"evaluatorCode":"TOV_TITLE_LENGTH",
                              "definitionDigest":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                              "versionBinding":{"evaluatorVersionId":"30000000-0000-0000-0000-000000000001",
                              "evaluatorVersion":4}}]}'::jsonb,
                            '2026-08-07T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO push_profile_v3_publication_snapshots
                    VALUES ('20000000-0000-0000-0000-000000000001',
                            '20000000-0000-0000-0000-000000000002',
                            'push-profile-v3-publication-snapshot-v1',
                            '{"resolvedEvaluators":[{"evaluatorCode":"TOV_SUBJECT_LENGTH"}]}'::jsonb,
                            '2026-08-06T00:00:00Z')
                    """);
            apply(connection, "V556__Backfill_v4_publications_from_exact_v3_snapshots.sql");
            apply(connection, "V556__Backfill_v4_publications_from_exact_v3_snapshots.sql");

            try (ResultSet result = statement.executeQuery("""
                    SELECT profile_version, published_by,
                           published_at = '2026-08-07T00:00:00Z'::timestamptz
                               AS exact_published_at,
                           evaluator_bindings_json -> 0 ->> 'evaluatorCode' AS evaluator_code,
                           evaluator_bindings_json -> 0 ->> 'evaluatorVersionId' AS evaluator_version_id,
                           evaluator_bindings_json -> 0 ->> 'definitionDigest' AS definition_digest
                    FROM push_evaluator_profile_v4_publications
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getLong("profile_version")).isEqualTo(7L);
                assertThat(result.getString("published_by")).isEqualTo("pcqg-e9-v3-backfill");
                assertThat(result.getBoolean("exact_published_at")).isTrue();
                assertThat(result.getString("evaluator_code")).isEqualTo("TOV_TITLE_LENGTH");
                assertThat(result.getString("evaluator_version_id"))
                        .isEqualTo("30000000-0000-0000-0000-000000000001");
                assertThat(result.getString("definition_digest"))
                        .isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
                assertThat(result.next()).isFalse();
            }
        }
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String migration) throws Exception {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("db/migration/" + migration)) {
            assertThat(input).isNotNull();
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }
}
