package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PostRunEvidencePackagePostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void v360KeepsPackagesAppendOnlyAndValidatesCandidateLineage() throws Exception {
        UUID trajectoryId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID traceItemId = UUID.randomUUID();
        UUID scopeItemId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String snapshotJson = """
                {"trajectoryId":"%s","provenance":"REAL","runtimeModeId":"TMS_WORKER","runtimeModeFingerprint":"mode_fp","eventCount":1,"traceEvents":["agent_runtime_started"]}
                """.formatted(trajectoryId).trim();
        String packageHash = sha256(snapshotJson);
        String itemPayloadHash = sha256("{}");
        String itemIdsJson = "[\"%s\",\"%s\",\"%s\"]".formatted(itemId, traceItemId, scopeItemId);

        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("CREATE TABLE agent_runtime_trajectories(id UUID PRIMARY KEY)");
            statement.execute("""
                    CREATE TABLE agent_post_run_reviews(
                        id UUID PRIMARY KEY,
                        outcome VARCHAR(64),
                        status VARCHAR(40) NOT NULL DEFAULT 'RUNNING',
                        tenant_id TEXT,
                        project_id TEXT,
                        workspace_id TEXT,
                        session_id TEXT,
                        runtime_mode_id TEXT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE agent_learning_candidates(
                        id UUID PRIMARY KEY,
                        status VARCHAR(40) NOT NULL,
                        gate_verdict VARCHAR(40),
                        integrity_status VARCHAR(80),
                        integrity_reason VARCHAR(160),
                        excluded_from_learning BOOLEAN NOT NULL DEFAULT FALSE,
                        source_trajectory_id UUID,
                        tenant_id TEXT,
                        project_id UUID,
                        workspace_id TEXT,
                        session_id UUID,
                        runtime_mode_id TEXT
                    )
                    """);
            apply(connection, "V360__Freeze_post_run_evidence_packages.sql");
            statement.execute("INSERT INTO agent_runtime_trajectories(id) VALUES ('" + trajectoryId + "')");
            statement.execute("""
                    INSERT INTO agent_post_run_reviews(
                        id, tenant_id, project_id, workspace_id, session_id, runtime_mode_id
                    ) VALUES ('%s', 'tenant-a', '%s', 'workspace-a', '%s', 'TMS_WORKER')
                    """.formatted(reviewId, projectId, sessionId));
            statement.execute("""
                    INSERT INTO agent_post_run_evidence_packages(
                        id, review_id, trajectory_id, schema_version, provenance,
                        integrity_status, completeness_status, production_eligible,
                        snapshot_json, snapshot_hash, item_set_hash
                    ) VALUES (
                        '%s', '%s', '%s', 'post-run-evidence-v1', 'REAL',
                        'VERIFIED', 'COMPLETE', TRUE,
                        '%s', '%s', '%s'
                    )
                    """.formatted(packageId, reviewId, trajectoryId, snapshotJson, packageHash, "b".repeat(64)));
            statement.execute("""
                    INSERT INTO agent_post_run_evidence_items(
                        id, package_id, ordinal_no, item_type, source_ref, source_version,
                        content_hash, integrity_status, trust_level, observed_at,
                        payload_json, payload_hash
                    ) VALUES (
                        '%s', '%s', 0, 'TRAJECTORY', '%s', 'v1',
                        '%s', 'VERIFIED', 'DURABLE_DATABASE', clock_timestamp(),
                        '{}', '%s'
                    ), (
                        '%s', '%s', 1, 'TRACE_EVENT_SET', '%s#trace', 'v1',
                        '%s', 'VERIFIED', 'DERIVED_FROM_TRAJECTORY', clock_timestamp(),
                        '{}', '%s'
                    ), (
                        '%s', '%s', 2, 'SCOPE_BINDING', '%s#scope', 'v1',
                        '%s', 'VERIFIED', 'DERIVED_FROM_VERIFIED_TRAJECTORY', clock_timestamp(),
                        '{}', '%s'
                    )
                    """.formatted(
                    itemId, packageId, trajectoryId, "c".repeat(64), itemPayloadHash,
                    traceItemId, packageId, trajectoryId, "d".repeat(64), itemPayloadHash,
                    scopeItemId, packageId, trajectoryId, "e".repeat(64), itemPayloadHash));

            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning,
                        evidence_package_id, evidence_package_hash, evidence_item_ids_json,
                        source_trajectory_id, tenant_id, project_id, workspace_id, session_id, runtime_mode_id
                    ) VALUES (
                        '%s', 'DRAFT', NULL, 'VERIFIED_IMMUTABLE_EVIDENCE', FALSE,
                        '%s', '%s', '%s',
                        '%s', 'tenant-a', '%s', 'workspace-a', '%s', 'TMS_WORKER'
                    )
                    """.formatted(
                    UUID.randomUUID(), packageId, packageHash, itemIdsJson,
                    trajectoryId, projectId, sessionId)));

            statement.execute("""
                    UPDATE agent_post_run_reviews
                    SET evidence_package_id = '%s',
                        evidence_package_hash = '%s',
                        evidence_gate_verdict = 'ALLOW_CANDIDATE_CREATION'
                    WHERE id = '%s'
                    """.formatted(packageId, packageHash, reviewId));

            statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning,
                        evidence_package_id, evidence_package_hash, evidence_item_ids_json,
                        source_trajectory_id, tenant_id, project_id, workspace_id, session_id, runtime_mode_id
                    ) VALUES (
                        '%s', 'DRAFT', NULL, 'VERIFIED_IMMUTABLE_EVIDENCE', FALSE,
                        '%s', '%s', '%s',
                        '%s', 'tenant-a', '%s', 'workspace-a', '%s', 'TMS_WORKER'
                    )
                    """.formatted(
                    UUID.randomUUID(), packageId, packageHash, itemIdsJson,
                    trajectoryId, projectId, sessionId));

            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_post_run_evidence_packages SET snapshot_json = '{}' WHERE id = '" + packageId + "'"));
            assertSqlState("23514", () -> statement.execute(
                    "DELETE FROM agent_post_run_evidence_items WHERE id = '" + itemId + "'"));
            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_post_run_reviews SET evidence_gate_verdict = 'BLOCK_BY_SAFETY' "
                            + "WHERE id = '" + reviewId + "'"));
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning,
                        evidence_package_id, evidence_package_hash, evidence_item_ids_json,
                        source_trajectory_id, tenant_id, project_id, workspace_id, session_id, runtime_mode_id
                    ) VALUES (
                        '%s', 'DRAFT', NULL, 'VERIFIED_IMMUTABLE_EVIDENCE', FALSE,
                        '%s', '%s', '%s',
                        '%s', 'tenant-a', '%s', 'workspace-a', '%s', 'TMS_WORKER'
                    )
                    """.formatted(
                    UUID.randomUUID(), packageId, "f".repeat(64), itemIdsJson,
                    trajectoryId, projectId, sessionId)));
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning,
                        evidence_package_id, evidence_package_hash, evidence_item_ids_json,
                        source_trajectory_id, tenant_id, project_id, workspace_id, session_id, runtime_mode_id
                    ) VALUES (
                        '%s', 'DRAFT', NULL, 'VERIFIED_IMMUTABLE_EVIDENCE', FALSE,
                        '%s', '%s', '%s',
                        '%s', 'tenant-b', '%s', 'workspace-a', '%s', 'TMS_WORKER'
                    )
                    """.formatted(
                    UUID.randomUUID(), packageId, packageHash, itemIdsJson,
                    trajectoryId, projectId, sessionId)));
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning
                    ) VALUES ('%s', 'DRAFT', NULL, 'EVIDENCE_PACKAGE_MISSING', FALSE)
                    """.formatted(UUID.randomUUID())));

            statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, status, gate_verdict, integrity_status, excluded_from_learning
                    ) VALUES ('%s', 'DRAFT', 'NOT_EVALUATED', 'EVIDENCE_PACKAGE_MISSING', TRUE)
                    """.formatted(UUID.randomUUID()));
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (stream == null) {
                throw new IllegalStateException("Migration not found: " + migration);
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    private void assertSqlState(String sqlState, SqlAction action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo(sqlState);
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
