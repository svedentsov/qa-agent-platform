package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import db.migration.V853__Normalize_golden_preparation_history;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exact graph roundtrip and rollback with generated RAM values in isolated PostgreSQL. */
@Tag("push-quality-postgres")
class PushGoldenPreparationMigrationPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("preparation_topology").withUsername("qa").withPassword("qa");
    private static final ObjectMapper JSON = new ObjectMapper();
    private Connection db;
    private final UUID project = UUID.randomUUID(), program = UUID.randomUUID(), dataset = UUID.randomUUID();

    @BeforeAll static void start() throws Exception {
        POSTGRES.start(); try (var db = POSTGRES.createConnection(""); var sql = db.createStatement()) { sql.execute("CREATE ROLE qa_runtime NOLOGIN"); }
    }
    @AfterAll static void stop() { POSTGRES.stop(); }
    @BeforeEach void database() throws Exception {
        String name = "prep_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) { sql.execute("CREATE DATABASE " + name); }
        db = DriverManager.getConnection(POSTGRES.getJdbcUrl().replace(POSTGRES.getDatabaseName(), name), "qa", "qa");
        db.setAutoCommit(false);
        try (var sql = db.createStatement()) {
            sql.execute("""
                CREATE EXTENSION pgcrypto;
                CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_programs(id UUID PRIMARY KEY,project_id UUID,UNIQUE(id,project_id));
                CREATE TABLE push_quality_golden_pipeline_runs(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_datasets(id UUID PRIMARY KEY,project_id UUID,program_id UUID,
                    evaluator_code TEXT,UNIQUE(id,project_id,evaluator_code));
                ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO qa_runtime;
                """);
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V819__Store_golden_operator_artifacts_in_database.sql")));
            sql.execute("INSERT INTO test_case_projects VALUES ('" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_programs VALUES ('" + program + "','" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_datasets VALUES ('" + dataset + "','" + project + "','" + program + "','TOV_TECHNICAL')");
        }
        db.commit();
    }
    @AfterEach void close() throws Exception { db.rollback(); db.close(); }

    @Test void reconstructsEverySnapshotAndReusesUnchangedPacketsWithoutCollapsingMissingAndEmptyPlans() throws Exception {
        var expected = new ArrayList<ObjectNode>();
        ObjectNode root = root();
        expected.add(root.deepCopy());
        ObjectNode values = (ObjectNode) root.path("datasets").path("TOV_TECHNICAL");
        values.putObject("reviewPacketPlans"); expected.add(root.deepCopy());
        var plan = values.withObject("/reviewPacketPlans").putObject("REVIEWER_A")
            .put("identityHash", hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8))).put("schemaVersion", "technical-plan-v1");
        var packets = plan.putArray("packets");
        packets.addObject().put("number", 1).put("createdAt", "2026-09-13T12:00:00.1234567Z")
            .putArray("inputs").addObject().put("unitId", UUID.randomUUID().toString()).put("input", UUID.randomUUID().toString());
        expected.add(root.deepCopy());
        // Same data, later snapshot: atoms must be reused while the event itself remains present.
        root.put("updatedAt", "2026-09-13T12:00:01.7654321Z"); expected.add(root.deepCopy());
        values.put("lastDatasetRevision", 2); expected.add(root.deepCopy());
        for (int i = 0; i < expected.size(); i++) store("operator-checkpoint.json", i + 1, expected.get(i));
        store("operator-checkpoint.json.pre-authority-merge", 1, expected.getFirst());
        store("unrelated-source-metadata.json", 1, JSON.createObjectNode().put("count", 19));
        db.commit(); migrate(); db.commit();
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_snapshots")).isEqualTo(6);
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_stage_versions")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_dataset_versions")).isEqualTo(4);
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_plan_versions")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_packets")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_packet_inputs")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_migration_receipts")).isEqualTo(6);
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isOne();
        for (int i = 0; i < expected.size(); i++) {
            ObjectNode original = expected.get(i).deepCopy(); original.remove("redaction");
            try (var read = db.prepareStatement(RECONSTRUCT)) {
                read.setLong(1, i + 1);
                try (var result = read.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(original.equals(JSON.readTree(result.getString(1)))).as("exact snapshot graph, revision %d", i + 1).isTrue();
                }
            }
        }
        assertThat(count("""
            SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
            CROSS JOIN unnest(ARRAY['INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER']) capability
            WHERE n.nspname='public' AND c.relkind='r' AND c.relname LIKE 'push_quality_golden_preparation_%'
                AND has_table_privilege('qa_runtime',c.oid,capability)
            """)).isZero();
        try (var sql = db.createStatement()) {
            sql.execute("SET LOCAL ROLE qa_runtime");
            assertThat(count("SELECT count(*) FROM push_quality_golden_preparation_snapshots")).isEqualTo(6);
        }
    }

    @Test void aDatasetScopeMismatchRollsBackAllSnapshotsAndPreservesSourceVersions() throws Exception {
        ObjectNode root = root();
        store("operator-checkpoint.json", 1, root);
        ((ObjectNode) root.path("datasets").path("TOV_TECHNICAL")).put("goldenDatasetId", UUID.randomUUID().toString());
        store("operator-checkpoint.json", 2, root); db.commit();
        assertThatThrownBy(this::migrate).hasMessage("GOLDEN_PREPARATION_V853_DATASET_SCOPE_MISMATCH");
        db.rollback();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM pg_class WHERE relname='push_quality_golden_preparation_snapshots'")).isZero();
    }

    @Test void unknownRootInformationIsNeverSilentlyDiscarded() throws Exception {
        ObjectNode root = root(); root.put("notRecognized", UUID.randomUUID().toString());
        store("operator-checkpoint.json", 1, root); db.commit();
        assertThatThrownBy(this::migrate).hasMessage("GOLDEN_PREPARATION_V853_UNSUPPORTED_ROOT_FIELD");
        db.rollback(); assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isOne();
    }

    private ObjectNode root() {
        var root = JSON.createObjectNode().put("schemaVersion", "technical-progress-v1").put("projectId", project.toString())
            .put("programId", program.toString()).put("updatedAt", "2026-09-13T12:00:00.1234567Z");
        root.putObject("redaction").put("obsoletePolicy", false);
        root.putObject("stages").putObject("ANNOTATION").put("status", "IN_PROGRESS").put("completedCount", 1).put("requiredCount", 3);
        root.putObject("datasets").putObject("TOV_TECHNICAL").put("goldenDatasetId", dataset.toString())
            .put("evaluatorCode", "TOV_TECHNICAL").put("lastDatasetRevision", 1);
        return root;
    }
    private void store(String key, long revision, ObjectNode value) throws Exception {
        byte[] bytes = JSON.writeValueAsBytes(value);
        try (var insert = db.prepareStatement("""
            INSERT INTO push_quality_golden_operator_artifact_versions(project_id,program_id,artifact_key,revision,payload,payload_sha256,content_type)
            VALUES (?,?,?,?,?,?,'application/json')
            """)) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key); insert.setLong(4, revision);
            insert.setBytes(5, bytes); insert.setString(6, hash(bytes)); insert.executeUpdate();
        }
        try (var insert = db.prepareStatement("""
            INSERT INTO push_quality_golden_operator_artifact_heads VALUES (?,?,?,?)
            ON CONFLICT(project_id,program_id,artifact_key) DO UPDATE SET revision=excluded.revision
            """)) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key); insert.setLong(4, revision); insert.executeUpdate();
        }
    }
    private void migrate() throws Exception {
        Context context = mock(Context.class); when(context.getConnection()).thenReturn(db);
        when(context.getConfiguration()).thenReturn(Flyway.configure().dataSource(db.getMetaData().getURL(), "qa", "qa"));
        new V853__Normalize_golden_preparation_history().migrate(context);
    }
    private long count(String query) throws Exception { try (var sql = db.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); } }
    private static String hash(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }

    private static final String RECONSTRUCT = """
        SELECT s.root_fields || jsonb_build_object(
            'stages',COALESCE((SELECT jsonb_object_agg(l.stage_name,v.stage_values)
                FROM push_quality_golden_preparation_snapshot_stages l
                JOIN push_quality_golden_preparation_stage_versions v ON v.id=l.stage_version_id WHERE l.owner_id=s.id),'{}'),
            'datasets',COALESCE((SELECT jsonb_object_agg(l.dataset_key,d.state_values || CASE WHEN d.review_plans_recorded THEN
                jsonb_build_object('reviewPacketPlans',COALESCE((SELECT jsonb_object_agg(lp.plan_name,p.plan_metadata || jsonb_build_object(
                    'packets',COALESCE((SELECT jsonb_agg(pk.packet_metadata || jsonb_build_object('inputs',COALESCE((SELECT jsonb_agg(i.input_value ORDER BY i.ordinal)
                        FROM push_quality_golden_preparation_packet_inputs i WHERE i.packet_id=pk.id),'[]')) ORDER BY pp.ordinal)
                        FROM push_quality_golden_preparation_plan_packets pp JOIN push_quality_golden_preparation_packets pk ON pk.id=pp.packet_id
                        WHERE pp.plan_version_id=p.id),'[]')))
                    FROM push_quality_golden_preparation_dataset_plans lp JOIN push_quality_golden_preparation_plan_versions p ON p.id=lp.plan_version_id
                    WHERE lp.owner_id=d.id),'{}')) ELSE '{}'::jsonb END)
                FROM push_quality_golden_preparation_snapshot_datasets l
                JOIN push_quality_golden_preparation_dataset_versions d ON d.id=l.dataset_version_id WHERE l.owner_id=s.id),'{}'))
        FROM push_quality_golden_preparation_snapshots s WHERE s.origin='PROGRAM_PROGRESS' AND s.source_revision=?
        """;
}
