package com.svedentsov.qa.orchestration.runtime.learning;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class AgentLearningEvaluationProofPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void v372RejectsMutationAndUnboundPositiveProof() throws Exception {
        UUID candidateId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID evaluationSetId = UUID.randomUUID();
        UUID evaluationRunId = UUID.randomUUID();
        String artifactJson = "{\"candidateId\":\"%s\",\"patch\":{\"retry\":2}}".formatted(candidateId);
        String artifactHash = sha256(artifactJson);
        String candidateJson = "{\"candidateId\":\"%s\",\"artifactHash\":\"%s\"}"
                .formatted(candidateId, artifactHash);
        String candidateHash = sha256(candidateJson);
        String setJson = """
                {"candidateRevisionId":"%s","candidateRevisionHash":"%s","datasetId":"golden","datasetVersion":"v1","evaluatorVersion":"paired-evaluator-v7","examples":[{"exampleId":"a","sourceRef":"golden:a","trajectoryId":"%s","contentHash":"%s","integrityHash":"%s","integrityStatus":"VERIFIED","provenance":"REAL","datasetRole":"EVALUATION","datasetId":"golden","datasetVersion":"v1","evaluatorVersion":"paired-evaluator-v7","baselineScore":0.6,"candidateScore":0.7},{"exampleId":"b","sourceRef":"golden:b","trajectoryId":"%s","contentHash":"%s","integrityHash":"%s","integrityStatus":"VERIFIED","provenance":"REAL","datasetRole":"EVALUATION","datasetId":"golden","datasetVersion":"v1","evaluatorVersion":"paired-evaluator-v7","baselineScore":0.7,"candidateScore":0.8}]}
                """.formatted(
                revisionId,
                candidateHash,
                UUID.randomUUID(), "1".repeat(64), "2".repeat(64),
                UUID.randomUUID(), "3".repeat(64), "4".repeat(64)
        ).trim();
        String setHash = sha256(setJson);
        String trainingJson = "[\"trajectory:training\"]";
        String trainingHash = sha256(trainingJson);

        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            createLegacyTables(statement);
            apply(connection, "V372__Freeze_agent_learning_evaluation_proofs.sql");
            statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, candidate_type, status, gate_verdict, target_ref, summary,
                        patch_json, risk_json, evaluation_summary_json, candidate_schema_version
                    ) VALUES ('%s', 'SKILL_PATCH', 'DRAFT', 'NOT_EVALUATED', 'skill-a', 'candidate',
                              '{"retry":2}', '{}', '{}', 'learning-candidate-v2')
                    """.formatted(candidateId));
            statement.execute("""
                    INSERT INTO agent_learning_candidate_revisions(
                        id, candidate_id, version_ref, schema_version,
                        candidate_snapshot_json, candidate_hash,
                        artifact_schema_version, artifact_snapshot_json, artifact_hash,
                        artifact_verification_status
                    ) VALUES ('%s', '%s', 'candidate:%s:v1', 'learning-candidate-evaluation-v1',
                              '%s', '%s', 'learning-candidate-artifact-v1', '%s', '%s', 'VERIFIED')
                    """.formatted(
                    revisionId, candidateId, candidateId,
                    candidateJson, candidateHash, artifactJson, artifactHash));
            statement.execute("""
                    UPDATE agent_learning_candidates
                    SET frozen_candidate_revision_id = '%s',
                        frozen_candidate_version_ref = 'candidate:%s:v1',
                        frozen_candidate_hash = '%s',
                        frozen_artifact_hash = '%s'
                    WHERE id = '%s'
                    """.formatted(revisionId, candidateId, candidateHash, artifactHash, candidateId));
            statement.execute("""
                    INSERT INTO agent_learning_evaluation_sets(
                        id, candidate_revision_id, version_ref, evaluator_version,
                        snapshot_json, snapshot_hash, example_count,
                        training_references_json, training_references_hash
                    ) VALUES ('%s', '%s', 'evaluation-set:golden:v1', 'paired-evaluator-v7',
                              '%s', '%s', 2, '%s', '%s')
                    """.formatted(
                    evaluationSetId, revisionId, setJson, setHash, trainingJson, trainingHash));
            statement.execute("""
                    INSERT INTO agent_learning_evaluation_runs(
                        id, candidate_id, status, gate_verdict, trajectory_set_id,
                        score_before, score_after, score_delta,
                        hard_failures_json, soft_findings_json, summary_json,
                        candidate_revision_id, candidate_revision_hash,
                        candidate_artifact_hash, candidate_artifact_verification_status,
                        evaluation_set_id, evaluation_set_hash, evaluator_version,
                        sample_size, standard_error, confidence_level,
                        confidence_lower_bound, minimum_score_delta, confidence_condition_met
                    ) VALUES (
                        '%s', '%s', 'PASSED', 'PASSED', 'evaluation-set:%s',
                        0.60, 0.70, 0.10, '[]', '[]', '{}',
                        '%s', '%s', '%s', 'VERIFIED',
                        '%s', '%s', 'paired-evaluator-v7',
                        2, 0, 0.95, 0.10, 0.03, TRUE
                    )
                    """.formatted(
                    evaluationRunId, candidateId, evaluationSetId,
                    revisionId, candidateHash, artifactHash, evaluationSetId, setHash));

            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_learning_candidate_revisions SET version_ref = 'changed' WHERE id = '" + revisionId + "'"));
            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_learning_evaluation_sets SET evaluator_version = 'changed' WHERE id = '" + evaluationSetId + "'"));
            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_learning_evaluation_runs SET score_delta = 0.20 WHERE id = '" + evaluationRunId + "'"));
            assertSqlState("23514", () -> statement.execute(
                    "UPDATE agent_learning_candidates SET patch_json = '{\"retry\":9}' WHERE id = '" + candidateId + "'"));
            String duplicateSetJson = setJson.replace("\"exampleId\":\"b\"", "\"exampleId\":\"a\"");
            String duplicateSetHash = sha256(duplicateSetJson);
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_evaluation_sets(
                        id, candidate_revision_id, version_ref, evaluator_version,
                        snapshot_json, snapshot_hash, example_count,
                        training_references_json, training_references_hash
                    ) VALUES ('%s', '%s', 'evaluation-set:duplicate:v1', 'paired-evaluator-v7',
                              '%s', '%s', 2, '%s', '%s')
                    """.formatted(
                    UUID.randomUUID(), revisionId, duplicateSetJson, duplicateSetHash,
                    trainingJson, trainingHash)));
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_evaluation_runs(
                        id, candidate_id, status, gate_verdict, trajectory_set_id,
                        score_before, score_after, score_delta,
                        hard_failures_json, soft_findings_json, summary_json
                    ) VALUES ('%s', '%s', 'PASSED', 'PASSED', 'forged', 0, 1, 1, '[]', '[]', '{}')
                    """.formatted(UUID.randomUUID(), candidateId)));
            UUID forgedCandidateId = UUID.randomUUID();
            String forgedCandidateJson = "{\"candidateId\":\"%s\",\"artifactHash\":\"%s\"}"
                    .formatted(forgedCandidateId, artifactHash);
            statement.execute("""
                    INSERT INTO agent_learning_candidates(
                        id, candidate_type, status, gate_verdict, target_ref, summary,
                        patch_json, risk_json, evaluation_summary_json, candidate_schema_version
                    ) VALUES ('%s', 'SKILL_PATCH', 'DRAFT', 'NOT_EVALUATED', 'skill-b', 'forged',
                              '{}', '{}', '{}', 'learning-candidate-v2')
                    """.formatted(forgedCandidateId));
            assertSqlState("23514", () -> statement.execute("""
                    INSERT INTO agent_learning_candidate_revisions(
                        id, candidate_id, version_ref, schema_version,
                        candidate_snapshot_json, candidate_hash,
                        artifact_schema_version, artifact_snapshot_json, artifact_hash,
                        artifact_verification_status
                    ) VALUES ('%s', '%s', 'candidate:forged:v1', 'v1',
                              '%s', '%s', 'v1', '%s', '%s', 'VERIFIED')
                    """.formatted(
                    UUID.randomUUID(), forgedCandidateId, forgedCandidateJson,
                    "f".repeat(64), artifactJson, artifactHash)));

            statement.execute("""
                    INSERT INTO agent_learning_evaluation_runs(
                        id, candidate_id, status, gate_verdict, trajectory_set_id,
                        score_before, score_after, score_delta,
                        hard_failures_json, soft_findings_json, summary_json
                    ) VALUES ('%s', '%s', 'NOT_EVALUATED', 'NOT_EVALUATED', 'empty', 0, 0, 0,
                              '[]', '["insufficient_data"]', '{}')
                    """.formatted(UUID.randomUUID(), candidateId));
        }
    }

    private void createLegacyTables(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE agent_learning_candidates(
                    id UUID PRIMARY KEY,
                    candidate_type VARCHAR(40) NOT NULL,
                    status VARCHAR(40) NOT NULL,
                    gate_verdict VARCHAR(40),
                    tenant_id TEXT,
                    project_id UUID,
                    workspace_id TEXT,
                    session_id UUID,
                    source_proposal_id UUID,
                    source_trajectory_id UUID,
                    source_execution_id UUID,
                    source_agent TEXT,
                    target_ref TEXT NOT NULL,
                    runtime_mode_id TEXT,
                    summary TEXT NOT NULL,
                    rationale TEXT,
                    patch_json TEXT NOT NULL DEFAULT '{}',
                    risk_json TEXT NOT NULL DEFAULT '{}',
                    evaluation_summary_json TEXT NOT NULL DEFAULT '{}',
                    evidence_package_id UUID,
                    evidence_package_hash CHAR(64),
                    evidence_item_ids_json TEXT NOT NULL DEFAULT '[]',
                    candidate_schema_version VARCHAR(32) NOT NULL DEFAULT 'learning-candidate-v2'
                )
                """);
        statement.execute("""
                CREATE TABLE agent_learning_evaluation_runs(
                    id UUID PRIMARY KEY,
                    candidate_id UUID NOT NULL REFERENCES agent_learning_candidates(id),
                    status VARCHAR(40) NOT NULL,
                    gate_verdict VARCHAR(40) NOT NULL,
                    trajectory_set_id TEXT NOT NULL,
                    baseline_version_ref TEXT,
                    candidate_version_ref TEXT,
                    score_before NUMERIC(12,6) NOT NULL DEFAULT 0,
                    score_after NUMERIC(12,6) NOT NULL DEFAULT 0,
                    score_delta NUMERIC(12,6) NOT NULL DEFAULT 0,
                    hard_failures_json TEXT NOT NULL DEFAULT '[]',
                    soft_findings_json TEXT NOT NULL DEFAULT '[]',
                    summary_json TEXT NOT NULL DEFAULT '{}',
                    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    finished_at TIMESTAMPTZ
                )
                """);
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
