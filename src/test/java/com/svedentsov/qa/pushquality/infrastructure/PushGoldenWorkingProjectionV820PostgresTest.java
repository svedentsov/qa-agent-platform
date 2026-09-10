package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real V818 triggers under production default ACLs; all values are generated in memory. */
@Tag("push-quality-postgres")
class PushGoldenWorkingProjectionV820PostgresTest {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final String SYNC = "public.push_quality_sync_golden_working_value_v818(uuid,uuid,uuid)";
    private static final String DECODE = "public.push_quality_normalized_dataset_payload_v818(bytea)";

    @BeforeAll static void prepare() throws Exception {
        PG.start();
        try (var admin = connection(null)) {
            execute(admin, """
                CREATE ROLE qa_migrator NOLOGIN;
                CREATE ROLE qa_runtime NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
                CREATE ROLE acl_observer NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
                GRANT USAGE, CREATE ON SCHEMA public TO qa_migrator;
                GRANT USAGE ON SCHEMA public TO qa_runtime, acl_observer;
                ALTER DEFAULT PRIVILEGES FOR ROLE qa_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
                """);
        }
        try (var migrator = connection("qa_migrator")) {
            // Only the pre-V818 module schema is simplified. The complete production
            // migration, trigger bodies, invoker execution and SQL constraints run here.
            execute(migrator, """
                CREATE TABLE push_quality_golden_datasets (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, evaluator_code TEXT NOT NULL,
                    created_by TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL);
                CREATE TABLE push_quality_datasets (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, name TEXT, description TEXT,
                    purpose TEXT, status TEXT, revision BIGINT, created_by TEXT, created_at TIMESTAMPTZ,
                    updated_by TEXT, updated_at TIMESTAMPTZ);
                CREATE TABLE push_quality_dataset_items (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, dataset_id UUID NOT NULL REFERENCES push_quality_datasets,
                    item_name VARCHAR(100), push_title VARCHAR(100), push_body VARCHAR(100), user_id TEXT,
                    insight_title VARCHAR(100), insight_description VARCHAR(100), subject_group_key TEXT,
                    locale TEXT, platform TEXT, campaign_type TEXT, overall_verdict TEXT,
                    evaluator_expectations JSONB, label_status TEXT, lifecycle TEXT, revision BIGINT,
                    created_by TEXT, created_at TIMESTAMPTZ, updated_by TEXT, updated_at TIMESTAMPTZ);
                CREATE TABLE push_quality_golden_dataset_source_items (
                    id UUID PRIMARY KEY, project_id UUID, golden_dataset_id UUID REFERENCES push_quality_golden_datasets,
                    ordinal INTEGER, evaluator_code TEXT, created_at TIMESTAMPTZ);
                CREATE TABLE push_quality_dataset_artifacts (
                    project_id UUID, scope_id UUID, artifact_id UUID, artifact_kind TEXT, payload BYTEA,
                    PRIMARY KEY(project_id,scope_id,artifact_id,artifact_kind));
                CREATE TABLE push_quality_golden_dataset_annotation_units (
                    id UUID PRIMARY KEY, project_id UUID, golden_dataset_id UUID, source_item_id UUID);
                CREATE TABLE push_quality_golden_dataset_oracles (
                    id UUID PRIMARY KEY, project_id UUID, golden_dataset_id UUID, unit_id UUID UNIQUE, final_label TEXT);
                GRANT SELECT,INSERT ON push_quality_golden_datasets, push_quality_golden_dataset_source_items,
                    push_quality_dataset_artifacts, push_quality_golden_dataset_annotation_units,
                    push_quality_golden_dataset_oracles TO qa_runtime;
                GRANT SELECT,INSERT,UPDATE ON push_quality_datasets,push_quality_dataset_items TO qa_runtime;
                """);
            migrate(migrator, "V818__Unify_golden_working_dataset_crud.sql");
        }
    }

    @AfterAll static void stop() { PG.stop(); }

    @Test void reproducesDeniedTriggerThenProjectsBothArrivalOrdersAndOraclesWithoutOverwritingEdits() throws Exception {
        try (var runtime = connection("qa_runtime"); var migrator = connection("qa_migrator");
             var observer = connection("acl_observer")) {
            UUID project = UUID.randomUUID();
            UUID dataset = UUID.randomUUID();
            UUID source = UUID.randomUUID();
            createDataset(runtime, project, dataset);
            String tablePrivileges = tablePrivileges(runtime);
            assertDenied(runtime, sourceInsert(project, dataset, source));
            assertThat(number(runtime, "SELECT count(*) FROM push_quality_golden_dataset_source_items")).isZero();
            assertThat(number(runtime, "SELECT count(*) FROM push_quality_dataset_items")).isZero();

            migrate(migrator, "V820__Grant_runtime_golden_working_projection_helpers.sql");
            migrate(migrator, "V820__Grant_runtime_golden_working_projection_helpers.sql");
            assertThat(tablePrivileges(runtime)).isEqualTo(tablePrivileges);
            for (String helper : new String[]{SYNC, DECODE}) {
                assertThat(value(runtime, "SELECT has_function_privilege(current_user,'" + helper + "','EXECUTE')")).isEqualTo("t");
                assertThat(value(observer, "SELECT has_function_privilege(current_user,'" + helper + "','EXECUTE')")).isEqualTo("f");
                assertThat(number(migrator, "SELECT count(*) FROM pg_proc WHERE oid='" + helper + "'::regprocedure AND NOT prosecdef"))
                    .as("helper retains invoker authority").isOne();
            }
            assertThat(value(runtime, "SELECT has_function_privilege(current_user,"
                + "'public.push_quality_golden_working_value_arrived_v818()','EXECUTE')")).isEqualTo("f");
            assertDenied(observer, "SELECT public.push_quality_sync_golden_working_value_v818(gen_random_uuid(),gen_random_uuid(),gen_random_uuid())");
            assertDenied(runtime, "DELETE FROM push_quality_golden_dataset_oracles");
            assertDenied(runtime, "UPDATE push_quality_golden_dataset_source_items SET ordinal=ordinal");

            for (int arrival = 0; arrival < 2; arrival++) {
                if (arrival > 0) {
                    dataset = UUID.randomUUID(); source = UUID.randomUUID();
                    createDataset(runtime, project, dataset);
                }
                String title = UUID.randomUUID().toString() + Character.toString(0x451);
                byte[] payload = payload(title);
                if (arrival == 0) {
                    execute(runtime, sourceInsert(project, dataset, source));
                    assertThat(number(runtime, "SELECT count(*) FROM push_quality_dataset_items WHERE dataset_id='" + dataset + "'")).isZero();
                    insertPayload(runtime, project, dataset, source, payload);
                } else {
                    insertPayload(runtime, project, dataset, source, payload);
                    execute(runtime, sourceInsert(project, dataset, source));
                }
                String item = "md5('golden-working-item-v1:'||'" + source + "')::uuid";
                String selector = " FROM push_quality_dataset_items WHERE id=" + item;
                assertThat(Boolean.parseBoolean(value(runtime, "SELECT (push_title='" + title + "')::text" + selector))).isTrue();
                assertThat(value(runtime, "SELECT label_status" + selector)).isEqualTo("UNLABELED");
                String revision = value(runtime, "SELECT revision FROM push_quality_datasets WHERE id='" + dataset + "'");
                sync(runtime, project, dataset, source);
                assertThat(value(runtime, "SELECT revision FROM push_quality_datasets WHERE id='" + dataset + "'")).isEqualTo(revision);
                sync(runtime, UUID.randomUUID(), dataset, source);
                assertThat(value(runtime, "SELECT revision FROM push_quality_datasets WHERE id='" + dataset + "'")).isEqualTo(revision);

                if (arrival == 1) {
                    execute(runtime, "UPDATE push_quality_dataset_items SET push_title=reverse(push_title),"
                        + "overall_verdict='PASS',evaluator_expectations='{}',updated_by='human-editor',revision=revision+1 WHERE id=" + item);
                }
                UUID unit = UUID.randomUUID();
                execute(runtime, "INSERT INTO push_quality_golden_dataset_annotation_units VALUES('" + unit + "','" + project
                    + "','" + dataset + "','" + source + "')");
                execute(runtime, "INSERT INTO push_quality_golden_dataset_oracles VALUES(gen_random_uuid(),'" + project
                    + "','" + dataset + "','" + unit + "','FAIL')");
                if (arrival == 0) {
                    assertThat(value(runtime, "SELECT label_status" + selector)).isEqualTo("ADJUDICATED");
                    assertThat(value(runtime, "SELECT overall_verdict" + selector)).isEqualTo("BLOCK");
                    assertThat(value(runtime, "SELECT evaluator_expectations->'SYNTHETIC_CHECK'->>'decision'" + selector)).isEqualTo("BLOCK");
                } else {
                    assertThat(value(runtime, "SELECT overall_verdict" + selector)).isEqualTo("PASS");
                    assertThat(Boolean.parseBoolean(value(runtime, "SELECT (push_title=reverse('" + title + "'))::text" + selector))).isTrue();
                }
                execute(runtime, "UPDATE push_quality_dataset_items SET lifecycle='ARCHIVED',updated_by='human-editor' WHERE id=" + item);
                revision = value(runtime, "SELECT revision FROM push_quality_datasets WHERE id='" + dataset + "'");
                sync(runtime, project, dataset, source);
                assertThat(value(runtime, "SELECT lifecycle" + selector)).isEqualTo("ARCHIVED");
                assertThat(value(runtime, "SELECT revision FROM push_quality_datasets WHERE id='" + dataset + "'")).isEqualTo(revision);
            }
            assertThat(number(runtime, "SELECT count(*) FROM push_quality_golden_dataset_oracles")).isEqualTo(2);
            assertThat(number(runtime, "SELECT count(*) FROM push_quality_dataset_items")).isEqualTo(2);
        }
    }

    private static void createDataset(Connection connection, UUID project, UUID dataset) throws SQLException {
        execute(connection, "INSERT INTO push_quality_golden_datasets VALUES('" + dataset + "','" + project
            + "','SYNTHETIC_CHECK',current_user,clock_timestamp())");
    }
    private static String sourceInsert(UUID project, UUID dataset, UUID source) {
        return "INSERT INTO push_quality_golden_dataset_source_items VALUES('" + source + "','" + project
            + "','" + dataset + "',1,'SYNTHETIC_CHECK',clock_timestamp())";
    }
    private static void insertPayload(Connection connection, UUID project, UUID dataset, UUID source, byte[] payload) throws SQLException {
        try (var statement = connection.prepareStatement("INSERT INTO push_quality_dataset_artifacts VALUES(?,?,?,'GOLDEN_DATASET_SOURCE',?)")) {
            statement.setObject(1, project); statement.setObject(2, dataset);
            statement.setObject(3, source); statement.setBytes(4, payload); statement.executeUpdate();
        }
    }
    private static byte[] payload(String title) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) {
            output.write(new byte[]{0x50,0x51,0x4e,0x52,2});
            for (String field : new String[]{title, UUID.randomUUID().toString(), "", ""}) {
                byte[] encoded = field.getBytes(StandardCharsets.UTF_8);
                output.writeInt(encoded.length); output.write(encoded);
            }
        }
        return bytes.toByteArray();
    }
    private static void sync(Connection connection, UUID project, UUID dataset, UUID source) throws SQLException {
        execute(connection, "SELECT public.push_quality_sync_golden_working_value_v818('" + project + "','" + dataset + "','" + source + "')");
    }
    private static Connection connection(String role) throws SQLException {
        var connection = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        if (role != null) execute(connection, "SET ROLE " + role);
        return connection;
    }
    private static String tablePrivileges(Connection connection) throws SQLException {
        return value(connection, "SELECT string_agg(table_name||':'||privilege_type,',' ORDER BY table_name,privilege_type)"
            + " FROM information_schema.role_table_grants WHERE grantee='qa_runtime'");
    }
    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }
    private static String value(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue(); return result.getString(1);
        }
    }
    private static long number(Connection connection, String sql) throws SQLException { return Long.parseLong(value(connection, sql)); }
    private static void assertDenied(Connection connection, String sql) {
        assertThatThrownBy(() -> execute(connection, sql)).isInstanceOf(SQLException.class)
            .extracting(error -> ((SQLException) error).getSQLState()).isEqualTo("42501");
    }
    private static void migrate(Connection connection, String name) throws Exception {
        try (var input = Objects.requireNonNull(PushGoldenWorkingProjectionV820PostgresTest.class.getResourceAsStream("/db/migration/" + name))) {
            execute(connection, new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
