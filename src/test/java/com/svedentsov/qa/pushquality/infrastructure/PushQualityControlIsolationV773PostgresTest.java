package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Real PostgreSQL behavioral proof for V773, with minimal typed upstream fixtures.
 * Full-chain migration compatibility is covered by the Golden repository PG suite. */
@Tag("push-quality-postgres")
class PushQualityControlIsolationV773PostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16@sha256:1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb")
            .asCompatibleSubstituteFor("postgres")).withDatabaseName("control_isolation_v773")
        .withUsername("qa").withPassword("qa");
    private static final UUID PROJECT = id("project"), GOLDEN = id("golden"), PLAN = id("plan"), PROGRAM = id("program"),
        CANDIDATE = id("candidate"), CONTROL = id("control"), REVISION = id("revision"), ANCHOR = id("anchor"),
        RUN = id("run"), PUBLICATION = id("publication"), LEAD = id("lead"), GRANT = id("grant");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PushEvaluatorQualityCanonicalizer CANONICAL = new PushEvaluatorQualityCanonicalizer(MAPPER);
    private static final String BINDING = "{\"executionConfiguration\":{\"inputs\":[{\"source\":\"TITLE\"},{\"source\":\"DESCRIPTION\"}]}}";
    private Connection connection;
    private Statement statement;

    @BeforeAll
    static void schema() throws Exception {
        POSTGRES.start();
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("""
                CREATE EXTENSION pgcrypto;
                CREATE ROLE qa_runtime NOLOGIN;
                CREATE TABLE push_quality_golden_datasets(id uuid primary key,project_id uuid,program_id uuid,evaluator_plan_id uuid,
                    evaluator_code text,anchor_evaluator_version_id uuid,authority_model text,status text,source_cutoff_at timestamptz);
                CREATE TABLE push_quality_golden_evaluator_plans(id uuid primary key,project_id uuid,program_id uuid,
                    evaluator_code text,evaluator_version_id uuid,profile_binding_snapshot jsonb);
                CREATE TABLE push_quality_golden_dataset_release_candidates(id uuid primary key,golden_dataset_id uuid,project_id uuid,
                    evaluator_code text,anchor_evaluator_version_id uuid,dataset_id uuid,revision_id uuid,authority_model text,assurance_model text);
                CREATE TABLE push_quality_datasets(id uuid primary key,project_id uuid,purpose text,status text);
                CREATE TABLE push_quality_dataset_revisions(id uuid primary key,project_id uuid,dataset_id uuid,purpose text,
                    content_sha256 text,item_count integer,contamination_status text,created_at timestamptz);
                CREATE TABLE push_quality_dataset_revision_items(revision_id uuid,project_id uuid,dataset_id uuid);
                CREATE TABLE push_quality_golden_dataset_source_items(project_id uuid);
                CREATE TABLE push_quality_dataset_test_runs(id uuid primary key,project_id uuid,dataset_id uuid,
                    dataset_revision_id uuid,created_at timestamptz,profile_publication_id uuid);
                CREATE TABLE push_evaluator_profile_publications(id uuid primary key,project_id uuid,evaluator_bindings_json jsonb);
                CREATE TABLE push_quality_golden_dataset_ai_control_evidence(id uuid primary key,test_run_id uuid,project_id uuid,
                    golden_dataset_id uuid,candidate_id uuid,evaluator_code text,anchor_evaluator_version_id uuid,dataset_id uuid,
                    revision_id uuid,verified_by_user_id uuid,control_recommendation text,assurance_model text,
                    completed_item_count integer,item_count integer,failed_item_count integer,matched_oracle_count integer);
                CREATE TABLE push_quality_golden_dataset_participants(golden_dataset_id uuid,project_id uuid,evaluator_code text,
                    participant_user_id uuid,participant_role text,principal_type text,revoked_at timestamptz,ai_principal_grant_id uuid);
                CREATE TABLE push_quality_golden_ai_principal_grants(id uuid,project_id uuid,principal_user_id uuid,
                    workflow_role text,revoked_at timestamptz);
                """);
            try (var resource = PushQualityControlIsolationV773PostgresTest.class.getResourceAsStream(
                "/db/migration/V773__Require_server_control_isolation_receipts.sql")) {
                assertThat(resource).isNotNull();
                sql.execute(new String(resource.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    @BeforeEach
    void fixture() throws Exception {
        connection = POSTGRES.createConnection("");
        statement = connection.createStatement();
        statement.execute("""
            TRUNCATE push_quality_golden_control_isolation_receipts,push_quality_golden_dataset_ai_control_evidence,
                push_quality_golden_datasets,push_quality_golden_evaluator_plans,push_quality_golden_dataset_release_candidates,
                push_quality_datasets,push_quality_dataset_revisions,push_quality_dataset_revision_items,
                push_quality_golden_dataset_source_items,push_quality_dataset_test_runs,push_evaluator_profile_publications,
                push_quality_golden_dataset_participants,push_quality_golden_ai_principal_grants CASCADE
            """);
        statement.execute("INSERT INTO push_quality_golden_evaluator_plans VALUES ('" + PLAN + "','" + PROJECT + "','" + PROGRAM
            + "','EXACT_CHECK','" + ANCHOR + "','" + BINDING + "')");
        statement.execute("INSERT INTO push_quality_golden_datasets VALUES ('" + GOLDEN + "','" + PROJECT + "','" + PROGRAM
            + "','" + PLAN + "','EXACT_CHECK','" + ANCHOR + "','AI_OPERATED','READY_TO_PUBLISH','2026-09-01Z')");
        statement.execute("INSERT INTO push_quality_golden_dataset_release_candidates VALUES ('" + CANDIDATE + "','" + GOLDEN
            + "','" + PROJECT + "','EXACT_CHECK','" + ANCHOR + "','" + id("source-dataset") + "','" + id("source-revision")
            + "','AI_OPERATED','INDEPENDENT_CONTROL')");
        statement.execute("INSERT INTO push_quality_datasets VALUES ('" + CONTROL + "','" + PROJECT + "','HELD_OUT','ACTIVE')");
        statement.execute("INSERT INTO push_quality_dataset_revisions VALUES ('" + REVISION + "','" + PROJECT + "','" + CONTROL
            + "','HELD_OUT','" + "a".repeat(64) + "',120,'CLEAN','2026-09-02Z')");
        statement.execute("INSERT INTO push_quality_dataset_revision_items SELECT '" + REVISION + "','" + PROJECT + "','" + CONTROL
            + "' FROM generate_series(1,120)");
        statement.execute("INSERT INTO push_quality_golden_dataset_source_items VALUES ('" + PROJECT + "')");
        statement.execute("INSERT INTO push_evaluator_profile_publications VALUES ('" + PUBLICATION + "','" + PROJECT + "','[" + BINDING + "]')");
        statement.execute("INSERT INTO push_quality_dataset_test_runs VALUES ('" + RUN + "','" + PROJECT + "','" + CONTROL + "','"
            + REVISION + "','2026-09-04Z','" + PUBLICATION + "')");
        statement.execute("INSERT INTO push_quality_golden_dataset_participants VALUES ('" + GOLDEN + "','" + PROJECT
            + "','EXACT_CHECK','" + LEAD + "','QA_LEAD','AI_AGENT',null,'" + GRANT + "')");
        statement.execute("INSERT INTO push_quality_golden_ai_principal_grants VALUES ('" + GRANT + "','" + PROJECT + "','" + LEAD + "','QA_LEAD',null)");
    }

    @AfterEach
    void close() throws Exception { statement.close(); connection.close(); }

    @Test
    void counterfeitCleanAndRunWithoutProofCannotBecomeIndependentControl() throws Exception {
        assertThatThrownBy(this::insertControl).isInstanceOf(SQLException.class)
            .hasMessageContaining("pre-run server isolation receipt");
        insertReceipt(evidence(), "a".repeat(64), BINDING);
        insertControl();
        assertThat(eligible()).isTrue();
    }

    @Test
    void exactReceiptMustPredateRunAndBindActualRuntimeInputSelection() throws Exception {
        insertReceipt(evidence(), "a".repeat(64), BINDING);
        statement.execute("UPDATE push_quality_dataset_test_runs SET created_at='2026-09-02Z'");
        assertThatThrownBy(this::insertControl).isInstanceOf(SQLException.class).hasMessageContaining("pre-run server isolation receipt");
        statement.execute("UPDATE push_quality_dataset_test_runs SET created_at='2026-09-04Z'");
        statement.execute("UPDATE push_evaluator_profile_publications SET evaluator_bindings_json='[{\"executionConfiguration\":{\"inputs\":[{\"source\":\"INSIGHT_TITLE\"}]}}]'");
        assertThatThrownBy(this::insertControl).isInstanceOf(SQLException.class).hasMessageContaining("pre-run server isolation receipt");
    }

    @Test
    void wrongBindingContentTargetAndInsufficientScopeCannotSealAReceipt() throws Exception {
        assertThatThrownBy(() -> insertReceipt(evidence(), "b".repeat(64), BINDING)).isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> insertReceipt(evidence(), "a".repeat(64), "{\"unusedMarker\":true}"))
            .isInstanceOf(SQLException.class);
        ObjectNode wrongTarget = evidence();
        wrongTarget.put("controlRevisionId", UUID.randomUUID().toString());
        assertThatThrownBy(() -> insertReceipt(wrongTarget, "a".repeat(64), BINDING)).isInstanceOf(SQLException.class);
        ObjectNode incompleteScope = evidence();
        incompleteScope.put("referenceCount", 0);
        assertThatThrownBy(() -> insertReceipt(incompleteScope, "a".repeat(64), BINDING)).isInstanceOf(SQLException.class)
            .hasMessageContaining("does not cover all Golden source datasets");
    }

    @Test
    void receiptCannotBeMutatedAndRevisionDriftOrRevocationBlocksEligibility() throws Exception {
        insertReceipt(evidence(), "a".repeat(64), BINDING);
        assertThatThrownBy(() -> statement.execute("UPDATE push_quality_golden_control_isolation_receipts SET audited_by='someone-else'"))
            .isInstanceOf(SQLException.class).hasMessageContaining("immutable");
        assertThatThrownBy(() -> statement.execute("DELETE FROM push_quality_golden_control_isolation_receipts"))
            .isInstanceOf(SQLException.class).hasMessageContaining("immutable");
        insertControl();
        assertThat(eligible()).isTrue();
        statement.execute("UPDATE push_quality_dataset_revisions SET content_sha256='" + "b".repeat(64) + "'");
        assertThat(eligible()).isFalse();
        statement.execute("UPDATE push_quality_dataset_revisions SET content_sha256='" + "a".repeat(64) + "', contamination_status='CONTAMINATED'");
        assertThat(eligible()).isFalse();
    }

    private void insertReceipt(ObjectNode evidence, String contentHash, String binding) throws Exception {
        String bindingCanonical = CANONICAL.canonicalJson(MAPPER.readTree(binding));
        String evidenceCanonical = CANONICAL.canonicalJson(evidence);
        try (var insert = connection.prepareStatement("""
            INSERT INTO push_quality_golden_control_isolation_receipts VALUES (
                ?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'2026-09-03Z')
            """)) {
            Object[] values = { UUID.randomUUID(), PROJECT, GOLDEN, CANDIDATE, "EXACT_CHECK", ANCHOR,
                CONTROL, REVISION, contentHash, 120, bindingCanonical, CANONICAL.sha256(MAPPER.readTree(binding)),
                evidenceCanonical, CANONICAL.sha256(evidence), "f".repeat(64), "d".repeat(64), "e".repeat(64), "server-auditor" };
            for (int i = 0; i < values.length; i++) insert.setObject(i + 1, values[i]);
            insert.executeUpdate();
        }
    }

    private void insertControl() throws SQLException {
        statement.execute("INSERT INTO push_quality_golden_dataset_ai_control_evidence VALUES ('" + UUID.randomUUID() + "','" + RUN
            + "','" + PROJECT + "','" + GOLDEN + "','" + CANDIDATE + "','EXACT_CHECK','" + ANCHOR + "','" + CONTROL
            + "','" + REVISION + "','" + LEAD + "','CONTROL_READY','INDEPENDENT_CONTROL',120,120,0,120)");
    }

    private boolean eligible() throws SQLException {
        try (var rows = statement.executeQuery("SELECT push_quality_golden_ai_control_release_eligible_v771('" + CANDIDATE + "','" + LEAD + "')")) {
            rows.next(); return rows.getBoolean(1);
        }
    }

    private ObjectNode evidence() throws Exception {
        var value = MAPPER.createObjectNode();
        value.put("schemaVersion", "ai-operated-golden-control-isolation-evidence-v1");
        value.put("projectId", PROJECT.toString()); value.put("goldenDatasetId", GOLDEN.toString());
        value.put("controlDatasetId", CONTROL.toString()); value.put("controlRevisionId", REVISION.toString());
        value.put("sourceCount", 120); value.put("referenceCount", 1);
        value.put("bindingHash", CANONICAL.sha256(MAPPER.readTree(BINDING)));
        value.put("referenceScopeHash", "f".repeat(64)); value.put("inputHash", "a".repeat(64));
        value.put("status", "PASSED"); value.put("containsSourceContent", false);
        value.set("checks", MAPPER.valueToTree(List.of("EXACT", "NORMALIZED", "SEMANTIC", "TEMPLATE", "NEAR")));
        value.put("analysisVersion", "golden-evaluator-consumed-input-isolation-v1");
        value.put("normalizationVersion", "push-golden-overlap-normalization-v1");
        value.put("semanticVersion", "push-golden-semantic-bag-v1");
        value.put("templateVersion", "push-golden-template-family-v1"); value.put("nearMatchThreshold", 0.85);
        return value;
    }

    private static UUID id(String label) { return UUID.nameUUIDFromBytes(label.getBytes(StandardCharsets.UTF_8)); }
}
