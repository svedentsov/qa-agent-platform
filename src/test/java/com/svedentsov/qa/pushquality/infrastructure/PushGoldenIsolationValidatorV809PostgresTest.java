package com.svedentsov.qa.pushquality.infrastructure;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.*;

/** Production role/default-ACL semantics with actual V805/V809, isolated PostgreSQL only. */
@Tag("push-quality-postgres")
class PushGoldenIsolationValidatorV809PostgresTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final String PROJECT = "11111111-1111-4111-8111-111111111111";
    private static final String DATASET = "22222222-2222-4222-8222-222222222222";
    private static final String USER = "33333333-3333-4333-8333-333333333333";
    private static final String VALIDATOR = "public.push_golden_isolation_projection_valid_v805(jsonb)";
    private static final String MIGRATION = "/db/migration/V809__Grant_runtime_golden_isolation_projection_validation.sql";

    @BeforeAll static void prepare() throws Exception {
        PG.start();
        try (var admin = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())) {
            execute(admin, """
                CREATE EXTENSION pgcrypto;
                CREATE ROLE qa_migrator LOGIN PASSWORD 'fixture-only';
                CREATE ROLE qa_runtime LOGIN PASSWORD 'fixture-only' NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT;
                CREATE ROLE acl_observer LOGIN PASSWORD 'fixture-only' NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT;
                GRANT USAGE, CREATE ON SCHEMA public TO qa_migrator;
                GRANT USAGE ON SCHEMA public TO qa_runtime, acl_observer;
                ALTER DEFAULT PRIVILEGES FOR ROLE qa_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
                """);
        }
        try (var migrator = connect("qa_migrator")) {
            execute(migrator, """
                CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
                CREATE TABLE iam_users(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_datasets(id UUID PRIMARY KEY,project_id UUID,evaluator_code TEXT,
                    UNIQUE(id,project_id,evaluator_code));
                CREATE TABLE push_content_revisions(id UUID PRIMARY KEY,project_id UUID,content_hash TEXT);
                GRANT SELECT ON push_content_revisions TO qa_runtime;
                INSERT INTO test_case_projects VALUES('%s');
                INSERT INTO iam_users VALUES('%s');
                INSERT INTO push_quality_golden_datasets VALUES('%s','%s','SYNTHETIC_CHECK');
                INSERT INTO push_content_revisions VALUES(gen_random_uuid(),'%s',repeat('a',64));
                """.formatted(PROJECT, USER, DATASET, PROJECT, PROJECT));
            migrate(migrator, "/db/migration/V805__Persist_project_golden_isolation_evidence.sql");
        }
    }

    @AfterAll static void stop() { PG.stop(); }

    @BeforeEach void resetGrant() throws Exception {
        try (var migrator = connect("qa_migrator")) {
            execute(migrator, "REVOKE ALL ON FUNCTION " + VALIDATOR + " FROM qa_runtime, PUBLIC");
            execute(migrator, "TRUNCATE push_quality_golden_isolation_evidence,push_quality_golden_isolation_backfills");
        }
    }

    @Test void reproducesPermissionFailureThenAllowsEvidenceBackfillAndExactSqlReplay() throws Exception {
        try (var runtime = connect("qa_runtime"); var migrator = connect("qa_migrator")) {
            assertThat(value(runtime, "SELECT current_user")).isEqualTo("qa_runtime");
            assertDenied(runtime, "SELECT public.push_golden_isolation_projection_valid_v805(" + projection() + ")");
            assertDenied(runtime, evidenceInsert("'OPERATIONAL_INGESTION'", projection()));
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_evidence")).isEqualTo("0");
            migrate(migrator, MIGRATION);
            assertThat(value(runtime, "SELECT public.push_golden_isolation_projection_valid_v805(" + projection() + ")")).isEqualTo("t");
            execute(runtime, evidenceInsert("'OPERATIONAL_INGESTION'", projection()));
            execute(runtime, evidenceInsert("'OPERATIONAL_INGESTION'", projection()));
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_evidence")).isEqualTo("1");
            // The same immutable evidence may support a backfill receipt.
            execute(runtime, evidenceInsert("'BACKFILL_FROM_ORIGINAL_FIELDS'", projection()));
            execute(runtime, backfillInsert()); execute(runtime, backfillInsert());
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_backfills")).isEqualTo("1");
            migrate(migrator, MIGRATION); // GRANT replay is harmless; no Flyway history edits.
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_evidence")).isEqualTo("1");
        }
    }

    @Test void preservesMalformedPayloadAndMutationCleanupBoundaries() throws Exception {
        try (var runtime = connect("qa_runtime"); var migrator = connect("qa_migrator"); var observer = connect("acl_observer")) {
            migrate(migrator, MIGRATION);
            assertThatThrownBy(() -> execute(runtime, evidenceInsert("'OPERATIONAL_INGESTION'", "'{}'::jsonb")))
                .isInstanceOf(SQLException.class).extracting(error -> ((SQLException) error).getSQLState()).isEqualTo("23514");
            execute(runtime, evidenceInsert("'OPERATIONAL_INGESTION'", projection())); execute(runtime, backfillInsert());
            for (String table : java.util.List.of("push_quality_golden_isolation_evidence", "push_quality_golden_isolation_backfills")) {
                assertDenied(runtime, "DELETE FROM " + table);
                assertDenied(runtime, "UPDATE " + table + " SET project_id=project_id");
                assertDenied(runtime, "TRUNCATE " + table);
                assertDenied(runtime, "ALTER TABLE " + table + " DISABLE TRIGGER ALL");
            }
            assertDenied(runtime, "SELECT public.cleanup_push_golden_isolation_lineage_v805()");
            assertDenied(runtime, "DELETE FROM push_content_revisions");
            assertDenied(observer, "SELECT public.push_golden_isolation_projection_valid_v805(" + projection() + ")");
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_evidence")).isEqualTo("1");
            assertThat(value(runtime, "SELECT count(*) FROM push_quality_golden_isolation_backfills")).isEqualTo("1");
        }
    }

    @Test void addsOnlyTheNamedInvokerExecutePrivilege() throws Exception {
        try (var runtime = connect("qa_runtime"); var migrator = connect("qa_migrator")) {
            String before = value(runtime, privileges());
            assertThat(value(runtime, "SELECT has_function_privilege(current_user,'" + VALIDATOR + "','EXECUTE')")).isEqualTo("f");
            migrate(migrator, MIGRATION);
            assertThat(value(runtime, privileges())).isEqualTo(before);
            assertThat(value(runtime, "SELECT has_function_privilege(current_user,'" + VALIDATOR + "','EXECUTE')")).isEqualTo("t");
            assertThat(value(runtime, "SELECT has_function_privilege(current_user,'public.cleanup_push_golden_isolation_lineage_v805()','EXECUTE')")).isEqualTo("f");
            assertThat(value(runtime, "SELECT count(*) FROM pg_proc WHERE oid='" + VALIDATOR + "'::regprocedure AND NOT prosecdef AND provolatile='i'")).isEqualTo("1");
            assertThat(value(migrator, "SELECT count(*) FROM pg_proc p, LATERAL aclexplode(p.proacl) a WHERE p.oid='" + VALIDATOR + "'::regprocedure AND a.grantee=0 AND a.privilege_type='EXECUTE'")).isEqualTo("0");
        }
    }

    private static String privileges() {
        return "SELECT string_agg(table_name||':'||privilege_type,',' ORDER BY table_name,privilege_type) FROM information_schema.role_table_grants WHERE grantee='qa_runtime'";
    }
    private static String projection() {
        return "jsonb_build_object('exact',repeat('a',64),'normalized',repeat('b',64),'semantic',repeat('c',64),'template',repeat('d',64),'nearFeatureIds',jsonb_build_array(repeat('e',64)))";
    }
    private static String evidenceInsert(String provenance, String projection) {
        return """
            INSERT INTO push_quality_golden_isolation_evidence(project_id,full_content_hash,algorithm_bundle_version,evidence_hash,evidence_json,provenance_kind)
            VALUES('%s',repeat('a',64),'fixture-v1',repeat('f',64),jsonb_build_object('projectId','%s','fullContentHash',repeat('a',64),
                'algorithmBundleVersion','fixture-v1','evidenceHash',repeat('f',64),'full',%s,'push',%s,'insight',NULL),%s)
            ON CONFLICT(project_id,full_content_hash,algorithm_bundle_version) DO NOTHING
            """.formatted(PROJECT, PROJECT, projection, projection, provenance);
    }
    private static String backfillInsert() {
        return """
            INSERT INTO push_quality_golden_isolation_backfills(project_id,golden_dataset_id,evaluator_code,idempotency_key_hash,
                request_fingerprint,algorithm_bundle_version,matched_content_hashes,actor_user_id,correlation_id)
            VALUES('%s','%s','SYNTHETIC_CHECK',repeat('1',64),repeat('2',64),'fixture-v1',jsonb_build_array(repeat('a',64)),'%s','%s')
            ON CONFLICT(project_id,golden_dataset_id,idempotency_key_hash) DO NOTHING
            """.formatted(PROJECT, DATASET, USER, USER);
    }
    private static Connection connect(String role) throws SQLException { return DriverManager.getConnection(PG.getJdbcUrl(), role, "fixture-only"); }
    private static void execute(Connection connection, String sql) throws SQLException { try (var s = connection.createStatement()) { s.execute(sql); } }
    private static String value(Connection connection, String sql) throws SQLException {
        try (var s = connection.createStatement(); var r = s.executeQuery(sql)) { assertThat(r.next()).isTrue(); return r.getString(1); }
    }
    private static void assertDenied(Connection connection, String sql) {
        assertThatThrownBy(() -> execute(connection, sql)).isInstanceOf(SQLException.class)
            .extracting(error -> ((SQLException) error).getSQLState()).isEqualTo("42501");
    }
    private static void migrate(Connection connection, String path) throws Exception {
        try (var stream = Objects.requireNonNull(PushGoldenIsolationValidatorV809PostgresTest.class.getResourceAsStream(path))) {
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
