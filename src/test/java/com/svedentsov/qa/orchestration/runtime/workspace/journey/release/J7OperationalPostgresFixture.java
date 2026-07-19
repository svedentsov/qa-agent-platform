package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Минимальная, но настоящая PostgreSQL-модель выполнений для сквозной проверки J7.
 * Она создаёт только факты, которые обычно записывает исполнитель рабочего пространства:
 * задачи, шаги, неизменяемые артефакты, проверенные квитанции и терминальное событие.
 */
final class J7OperationalPostgresFixture {

    static final String TENANT = "tenant-j7-operational";
    static final String RELEASE_ID = "release-2026-07-operational";
    static final String RELEASE_VERSION = "2026.07.13";
    static final String CANDIDATE_ID = "candidate-operational";
    static final String ENVIRONMENT = "staging";
    static final String SOURCE_REVISION = "7".repeat(40);
    private static final String BASE_REVISION = "6".repeat(40);
    private static final String WORKSPACE_RECEIPT_VERIFIER =
        "workspace-execution-artifact-store-v1";

    private static final Map<JourneySource, SourceSpec> SOURCE_SPECS = sourceSpecs();

    private final PostgreSQLContainer<?> postgres;
    private final ObjectMapper mapper;

    J7OperationalPostgresFixture(PostgreSQLContainer<?> postgres, ObjectMapper mapper) {
        this.postgres = postgres;
        this.mapper = mapper;
    }

    Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    DatabaseClient databaseClient() {
        ConnectionFactoryOptions options = ConnectionFactoryOptions.builder()
            .option(ConnectionFactoryOptions.DRIVER, "postgresql")
            .option(ConnectionFactoryOptions.HOST, postgres.getHost())
            .option(ConnectionFactoryOptions.PORT,
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT))
            .option(ConnectionFactoryOptions.DATABASE, postgres.getDatabaseName())
            .option(ConnectionFactoryOptions.USER, postgres.getUsername())
            .option(ConnectionFactoryOptions.PASSWORD, postgres.getPassword())
            .build();
        return DatabaseClient.create(ConnectionFactories.get(options));
    }

    Scope seedWorkspace(Connection connection, String createdBy) throws SQLException {
        Scope scope = new Scope(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            TENANT, UUID.randomUUID(), UUID.randomUUID());
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, ?, ?, ?, ?, 'J7 operational PostgreSQL test')
                """)) {
            statement.setObject(1, scope.boardId());
            statement.setString(2, scope.tenantId());
            statement.setObject(3, scope.projectId());
            statement.setString(4, scope.workspaceId().toString());
            statement.setObject(5, scope.sessionId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id)
                VALUES (?, ?, 'RUNNING', ?, 'TASK_WORKER', '{}', 0, 1, ?)
                """)) {
            statement.setObject(1, scope.rootTaskId());
            statement.setObject(2, scope.boardId());
            statement.setString(3, createdBy);
            statement.setString(4, "j7-root:" + scope.workspaceId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, task_title, status,
                    repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, ?, 'J7 operational release', 'READY',
                        '/repo', '/worktree', 'main', 'codex/j7-operational',
                        'DETERMINISTIC', 'j7-operational-fixture-v1',
                        'FROZEN', '{}', ?)
                """)) {
            statement.setObject(1, scope.workspaceId());
            statement.setObject(2, scope.boardId());
            statement.setObject(3, scope.rootTaskId());
            statement.setString(4, createdBy);
            statement.executeUpdate();
        }
        return scope;
    }

    Map<JourneySource, UUID> seedCompleteSourceRuns(
        Connection connection,
        Scope scope,
        Instant startedAt
    ) throws Exception {
        return seedCompleteSourceRuns(connection, scope, startedAt, EvidenceProfile.PASS);
    }

    Map<JourneySource, UUID> seedCompleteSourceRuns(
        Connection connection,
        Scope scope,
        Instant startedAt,
        EvidenceProfile profile
    ) throws Exception {
        ChangeSetProof changeSet = seedChangeSetProof(
            connection, scope, startedAt.minusSeconds(60));
        Map<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
        int offset = 0;
        for (JourneySource source : JourneySource.values()) {
            Instant sourceStartedAt = startedAt.plusSeconds(offset++ * 60L);
            String inputJson = source == JourneySource.J2_REGRESSION
                ? j2Input(changeSet)
                : source == JourneySource.J4_EXPLORATORY_UI
                    ? j4Input(scope, sourceStartedAt)
                : sourceInput(source);
            runs.put(source, seedSourceRun(
                connection, scope, source, sourceStartedAt,
                true, inputJson, SourceReceiptMutation.NONE, profile));
        }
        return Map.copyOf(runs);
    }

    UUID seedSourceRun(
        Connection connection,
        Scope scope,
        JourneySource source,
        Instant startedAt,
        boolean validReceiptDigest
    ) throws Exception {
        return seedSourceRun(
            connection, scope, source, startedAt, validReceiptDigest, sourceInput(source),
            SourceReceiptMutation.NONE, EvidenceProfile.PASS);
    }

    UUID seedSourceRun(
        Connection connection,
        Scope scope,
        JourneySource source,
        Instant startedAt,
        SourceReceiptMutation mutation
    ) throws Exception {
        return seedSourceRun(
            connection, scope, source, startedAt, true, sourceInput(source), mutation,
            EvidenceProfile.PASS);
    }

    private UUID seedSourceRun(
        Connection connection,
        Scope scope,
        JourneySource source,
        Instant startedAt,
        boolean validReceiptDigest,
        String inputJson,
        SourceReceiptMutation mutation,
        EvidenceProfile profile
    ) throws Exception {
        SourceReceiptMutation exactMutation = mutation == null
            ? SourceReceiptMutation.NONE : mutation;
        SourceSpec spec = SOURCE_SPECS.get(source);
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        Instant artifactAt = startedAt.plusSeconds(1);
        Instant verifiedAt = startedAt.plusSeconds(2);
        Instant terminalAt = startedAt.plusSeconds(3);
        String inputHash = sha256(inputJson);

        insertRun(connection, scope, runId, spec.route(), "ROUTE", startedAt,
            "source:" + source.name() + ":" + runId, "j7-source-fixture");
        insertTask(connection, scope.boardId(), taskId, "SUCCEEDED",
            "j7-source-worker", inputJson, 1L, "j7-source:" + runId);
        insertStep(connection, runId, stepId, taskId, spec.stepKey(),
            spec.capabilityId(), inputJson, inputHash, startedAt);

        Map<String, Map<String, Object>> artifactValues = sourceArtifactValues(
            source, scope, startedAt, profile == null ? EvidenceProfile.PASS : profile);
        List<Artifact> artifacts = new ArrayList<>();
        for (String artifactType : spec.artifactTypes()) {
            String payload = json(linkedMap(
                "schemaVersion", "workspace-step-artifact-v1",
                "artifactType", artifactType,
                "summary", "Проверенный результат " + source.name(),
                "value", artifactValues.get(artifactType)));
            Artifact artifact = new Artifact(
                UUID.randomUUID(), artifactType, payload, sha256(payload),
                payload.getBytes(StandardCharsets.UTF_8).length);
            insertArtifact(connection, scope, runId, stepId, taskId, artifact, artifactAt);
            artifacts.add(artifact);
        }

        List<Map<String, Object>> claims = artifacts.stream()
            .<Map<String, Object>>map(artifact -> linkedMap(
                "artifactId", artifact.id(),
                "artifactType", artifact.type(),
                "contentHash", artifact.hash(),
                "size", artifact.size(),
                "verificationId", exactMutation == SourceReceiptMutation.INVALID_VERIFICATION_ID
                    ? "" : "workspace-artifact:" + artifact.id()))
            .toList();
        String claimsJson = json(claims);
        String outputHash = artifacts.getFirst().hash();
        String verificationEvidenceHash = workspaceVerificationEvidenceHash(
            receiptId, scope, runId, stepId, taskId, spec.capabilityId(),
            inputHash, outputHash, artifacts);
        String receiptJson = json(linkedMap(
            "schemaVersion", "1.0",
            "receiptId", receiptId,
            "workspaceId", scope.workspaceId(),
            "boardId", scope.boardId(),
            "runId", runId,
            "stepId", stepId,
            "taskId", taskId,
            "tenantId", scope.tenantId(),
            "projectId", scope.projectId(),
            "sessionId", exactMutation == SourceReceiptMutation.FOREIGN_SESSION
                ? UUID.randomUUID() : scope.sessionId(),
            "workerId", "j7-source-worker",
            "fencingToken", 1,
            "capabilityId", spec.capabilityId(),
            "capabilityVersion", "1",
            "inputHash", inputHash,
            "outputHash", outputHash,
            "outcome", "SUCCEEDED",
            "exitCode", 0,
            "artifacts", claims,
            "verifierId", exactMutation == SourceReceiptMutation.VERIFIER_MISMATCH
                ? "untrusted-verifier-v1" : WORKSPACE_RECEIPT_VERIFIER,
            "verificationEvidenceHash",
            exactMutation == SourceReceiptMutation.EVIDENCE_HASH_MISMATCH
                ? "e".repeat(64) : verificationEvidenceHash,
            "verifiedAt", verifiedAt.toString()));
        String receiptDigest = validReceiptDigest ? sha256(receiptJson) : "f".repeat(64);

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id,
                    fencing_token, capability_id, capability_version, input_hash,
                    output_hash, outcome, exit_code, artifacts_json, verifier_id,
                    verification_evidence_hash, verified_at, receipt_digest,
                    receipt_json, created_at)
                VALUES (?, ?, ?, ?, ?, 'j7-source-worker', 1,
                        ?, '1', ?, ?, 'SUCCEEDED', 0,
                        ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, receiptId);
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, taskId);
            statement.setObject(5, scope.boardId());
            statement.setString(6, spec.capabilityId());
            statement.setString(7, inputHash);
            statement.setString(8, outputHash);
            statement.setString(9, claimsJson);
            statement.setString(10, WORKSPACE_RECEIPT_VERIFIER);
            statement.setString(11, verificationEvidenceHash);
            statement.setTimestamp(12, Timestamp.from(verifiedAt));
            statement.setString(13, receiptDigest);
            statement.setString(14, receiptJson);
            statement.setTimestamp(15, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, run_status,
                    step_status, receipt_id, details_json, created_at)
                VALUES (?, ?, ?, 'J7_SOURCE_STEP_SUCCEEDED', NULL, 'SUCCEEDED', ?, '{}', ?),
                       (?, ?, NULL, 'J7_SOURCE_RUN_SUCCEEDED', 'SUCCEEDED', NULL, NULL, '{}', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, receiptId);
            statement.setTimestamp(5, Timestamp.from(verifiedAt));
            statement.setObject(6, UUID.randomUUID());
            statement.setObject(7, runId);
            statement.setTimestamp(8, Timestamp.from(terminalAt));
            statement.executeUpdate();
        }
        return runId;
    }

    CapturedSelectionContext captureSelectionContext(
        Connection connection,
        Scope scope,
        Map<JourneySource, UUID> sourceRuns,
        String requestedBy,
        String idempotencyKey
    ) throws Exception {
        CaptureIds ids = CaptureIds.fresh();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT capture_id
                FROM create_agent_j7_release_context_capture(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?::jsonb, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, ids.captureId());
            statement.setObject(index++, ids.runId());
            statement.setObject(index++, ids.candidateStepId());
            statement.setObject(index++, ids.candidateTaskId());
            statement.setObject(index++, ids.candidateArtifactId());
            statement.setObject(index++, ids.candidateReceiptId());
            statement.setObject(index++, ids.candidateEvidenceId());
            statement.setObject(index++, ids.qualityStepId());
            statement.setObject(index++, ids.qualityTaskId());
            statement.setObject(index++, ids.qualityArtifactId());
            statement.setObject(index++, ids.qualityReceiptId());
            statement.setObject(index++, ids.qualityEvidenceId());
            statement.setObject(index++, scope.workspaceId());
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setString(index++, RELEASE_ID);
            statement.setString(index++, RELEASE_VERSION);
            statement.setString(index++, CANDIDATE_ID);
            statement.setString(index++, ENVIRONMENT);
            statement.setString(index++, json(sourceRuns));
            statement.setString(index++, requestedBy);
            statement.setString(index, idempotencyKey);
            try (var result = statement.executeQuery()) {
                if (!result.next() || !ids.captureId().equals(result.getObject(1, UUID.class))) {
                    throw new SQLException("V402 capture was not created");
                }
            }
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT capture.capture_id, capture.source_revision, capture.as_of,
                       capture.candidate_artifact_id,
                       candidate.content_hash AS candidate_content_hash,
                       capture.quality_artifact_id,
                       quality.content_hash AS quality_content_hash
                FROM agent_j7_release_context_captures capture
                JOIN agent_task_workspace_execution_artifacts candidate
                  ON candidate.artifact_id = capture.candidate_artifact_id
                JOIN agent_task_workspace_execution_artifacts quality
                  ON quality.artifact_id = capture.quality_artifact_id
                WHERE capture.capture_id = ?
                """)) {
            statement.setObject(1, ids.captureId());
            try (var result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("V402 capture is missing");
                return new CapturedSelectionContext(
                    result.getObject("capture_id", UUID.class),
                    result.getString("source_revision"),
                    result.getTimestamp("as_of").toInstant(),
                    result.getObject("candidate_artifact_id", UUID.class),
                    result.getString("candidate_content_hash").trim(),
                    result.getObject("quality_artifact_id", UUID.class),
                    result.getString("quality_content_hash").trim(),
                    Map.copyOf(sourceRuns));
            }
        }
    }

    private ChangeSetProof seedChangeSetProof(
        Connection connection,
        Scope scope,
        Instant startedAt
    ) throws Exception {
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        String inputJson = json(Map.of(
            "capture", "verified-change-set",
            "schemaVersion", "change-set-input-v1"));
        String inputHash = sha256(inputJson);
        Instant observedAt = startedAt.plusSeconds(1);
        Instant verifiedAt = startedAt.plusSeconds(2);
        String evidenceHash = scalar(connection,
            "SELECT workspace_change_set_capture_evidence_hash(?, ?, ?, ?)",
            inputHash, BASE_REVISION, SOURCE_REVISION, observedAt.toString()).trim();
        Artifact changeSet = artifact("qa.context.change-set", linkedMap(
            "schemaVersion", "qa-context-change-set-v1",
            "repositoryId", "qa-agent-platform",
            "baseRef", "main",
            "baseCommit", BASE_REVISION,
            "headRef", "HEAD",
            "headCommit", SOURCE_REVISION,
            "observedAt", observedAt.toString(),
            "evidenceHash", evidenceHash));

        insertRun(connection, scope, runId, "CONTEXT_CAPTURE", "CONTEXT_CAPTURE",
            startedAt, "change-set:" + runId, "postgres-j7-change-set");
        insertTask(connection, scope.boardId(), taskId, "SUCCEEDED",
            "postgres-j7-change-set", inputJson, 1L, "change-set:" + runId);
        insertStep(connection, runId, stepId, taskId, "capture-change-set",
            "qa.context.change-set.capture", inputJson, inputHash, startedAt);
        insertArtifact(connection, scope, runId, stepId, taskId, changeSet, observedAt);

        List<Map<String, Object>> claims = List.of(linkedMap(
            "artifactId", changeSet.id(),
            "artifactType", changeSet.type(),
            "contentHash", changeSet.hash(),
            "size", changeSet.size(),
            "verificationId", "postgres-j7-change-set:" + changeSet.id()));
        String claimsJson = json(claims);
        String receiptJson = json(linkedMap(
            "schemaVersion", "1.0",
            "receiptId", receiptId,
            "runId", runId,
            "stepId", stepId,
            "taskId", taskId,
            "inputHash", inputHash,
            "outputHash", changeSet.hash(),
            "outcome", "SUCCEEDED",
            "exitCode", 0,
            "artifacts", claims,
            "verifiedAt", verifiedAt.toString()));
        String receiptDigest = sha256(receiptJson);

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id,
                    fencing_token, capability_id, capability_version, input_hash,
                    output_hash, outcome, exit_code, artifacts_json, verifier_id,
                    verification_evidence_hash, verified_at, receipt_digest,
                    receipt_json, created_at)
                VALUES (?, ?, ?, ?, ?, 'postgres-j7-change-set', 1,
                        'qa.context.change-set.capture', '1', ?, ?, 'SUCCEEDED', 0,
                        ?, 'postgres-j7-change-set-verifier-v1', ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, receiptId);
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, taskId);
            statement.setObject(5, scope.boardId());
            statement.setString(6, inputHash);
            statement.setString(7, changeSet.hash());
            statement.setString(8, claimsJson);
            statement.setString(9, changeSet.hash());
            statement.setTimestamp(10, Timestamp.from(verifiedAt));
            statement.setString(11, receiptDigest);
            statement.setString(12, receiptJson);
            statement.setTimestamp(13, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_evidence_receipts(
                    id, workspace_id, run_id, step_id, task_id, worker_id,
                    fencing_token, execution_receipt_id, evidence_kind, origin,
                    integrity, result_status, content_hash, source_receipt_digest,
                    observed_at, verified_at, idempotency_key, created_at)
                VALUES (?, ?, ?, ?, ?, 'postgres-j7-change-set', 1, ?, 'CONTEXT',
                        'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, evidenceId);
            statement.setObject(2, scope.workspaceId());
            statement.setObject(3, runId);
            statement.setObject(4, stepId);
            statement.setObject(5, taskId);
            statement.setObject(6, receiptId);
            statement.setString(7, changeSet.hash());
            statement.setString(8, receiptDigest);
            statement.setTimestamp(9, Timestamp.from(verifiedAt));
            statement.setTimestamp(10, Timestamp.from(verifiedAt));
            statement.setString(11, "j7-change-set-evidence:" + evidenceId);
            statement.setTimestamp(12, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, run_status,
                    step_status, receipt_id, details_json, created_at)
                VALUES (?, ?, ?, 'CHANGE_SET_CAPTURE_SUCCEEDED', NULL, 'SUCCEEDED', ?, '{}', ?),
                       (?, ?, NULL, 'CHANGE_SET_CAPTURE_COMPLETED', 'SUCCEEDED', NULL, NULL, '{}', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, receiptId);
            statement.setTimestamp(5, Timestamp.from(verifiedAt));
            statement.setObject(6, UUID.randomUUID());
            statement.setObject(7, runId);
            statement.setTimestamp(8, Timestamp.from(verifiedAt.plusSeconds(1)));
            statement.executeUpdate();
        }
        return new ChangeSetProof(
            changeSet.id(), evidenceId, changeSet.hash(), verifiedAt);
    }

    private String sourceInput(JourneySource source) throws Exception {
        return json(Map.of(
            "journeySource", source.name(),
            "sourceRevision", SOURCE_REVISION,
            "schemaVersion", "j7-operational-source-input-v1"));
    }

    private String j2Input(ChangeSetProof proof) throws Exception {
        Map<String, Object> reference = linkedMap(
            "schemaVersion", 1,
            "kind", "CHANGE_SET",
            "artifactRef", proof.artifactId().toString(),
            "artifactId", proof.artifactId().toString(),
            "artifactType", "qa.context.change-set",
            "contentHash", proof.contentHash(),
            "evidenceId", proof.evidenceId().toString(),
            "evidenceSource", "workspace-evidence-receipt",
            "verifiedAt", proof.verifiedAt().toString());
        return json(Map.of(
            "workspaceJourneyAuthority", Map.of("contextReferences", List.of(reference))));
    }

    private String j4Input(Scope scope, Instant startedAt) throws Exception {
        return json(linkedMap(
            "schemaVersion", "j7-operational-j4-input-v2",
            "sourceRevision", SOURCE_REVISION,
            "deploymentRevision", SOURCE_REVISION,
            "deploymentEvidenceHash", proofHash(scope, startedAt, "j4-deployment")));
    }

    ReleaseRun seedReleaseRun(
        Connection connection,
        Scope scope,
        Instant startedAt,
        String requestedBy
    ) throws Exception {
        UUID runId = UUID.randomUUID();
        UUID scopeStepId = UUID.randomUUID();
        UUID scopeTaskId = UUID.randomUUID();
        UUID decisionStepId = UUID.randomUUID();
        UUID decisionTaskId = UUID.randomUUID();
        UUID publicationStepId = UUID.randomUUID();
        UUID publicationTaskId = UUID.randomUUID();
        String inputJson = json(Map.of(
            "releaseId", RELEASE_ID,
            "sourceRevision", SOURCE_REVISION,
            "schemaVersion", "j7-operational-release-input-v1"));
        String inputHash = sha256(inputJson);

        insertRun(connection, scope, runId, "J7_RELEASE_GATE", "ROUTE", startedAt,
            "release:" + runId, requestedBy);
        insertTask(connection, scope.boardId(), scopeTaskId, "RUNNING",
            "j7-release-worker", inputJson, 1L, "j7-release-scope:" + runId);
        insertTask(connection, scope.boardId(), decisionTaskId, "RUNNING",
            "j7-release-worker", inputJson, 1L, "j7-release-decision:" + runId);
        insertTask(connection, scope.boardId(), publicationTaskId, "RUNNING",
            "j7-publication-worker", inputJson, 1L, "j7-release-publication:" + runId);
        insertStep(connection, runId, scopeStepId, scopeTaskId, "release-scope",
            "qa.release.evidence", inputJson, inputHash, startedAt);
        insertStep(connection, runId, decisionStepId, decisionTaskId, "deterministic-decision",
            "qa.release.decision", inputJson, inputHash, startedAt.plusSeconds(1));
        insertStep(connection, runId, publicationStepId, publicationTaskId, "approved-publication",
            "qa.release.publish", inputJson, inputHash, startedAt.plusSeconds(2));

        Artifact candidate = artifact("qa.release.candidate", linkedMap(
            "schemaVersion", "j7-release-candidate-v1",
            "releaseId", RELEASE_ID,
            "candidateId", CANDIDATE_ID,
            "sourceRevision", SOURCE_REVISION));
        Artifact evidence = artifact("qa.release.evidence-selection", linkedMap(
            "schemaVersion", "j7-release-selection-request-v1",
            "sourceRevision", SOURCE_REVISION,
            "requiredSources", java.util.Arrays.stream(JourneySource.values())
                .map(Enum::name).toList()));
        insertArtifact(connection, scope, runId, scopeStepId, scopeTaskId,
            candidate, startedAt.plusSeconds(3));
        insertArtifact(connection, scope, runId, scopeStepId, scopeTaskId,
            evidence, startedAt.plusSeconds(3));

        Instant claimedAt = Instant.now().minusSeconds(5);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token)
                VALUES (?, 'j7-publication-worker', ?, ?, ?, 1)
                """)) {
            statement.setObject(1, publicationTaskId);
            statement.setTimestamp(2, Timestamp.from(claimedAt));
            statement.setTimestamp(3, Timestamp.from(claimedAt));
            statement.setTimestamp(4, Timestamp.from(Instant.now().plusSeconds(3_600)));
            statement.executeUpdate();
        }
        return new ReleaseRun(
            runId, scopeStepId, scopeTaskId, decisionStepId, decisionTaskId,
            publicationStepId, publicationTaskId,
            candidate.id(), candidate.hash(), evidence.id(), evidence.hash(), requestedBy);
    }

    ReleaseEvidenceSelectionRegistry.RegistrationCommand registration(
        Scope scope,
        ReleaseRun run,
        CapturedSelectionContext captured,
        Map<JourneySource, UUID> sourceRuns,
        String candidateId
    ) {
        return new ReleaseEvidenceSelectionRegistry.RegistrationCommand(
            UUID.randomUUID(), scope.workspaceId(), run.runId(), run.scopeStepId(),
            scope.tenantId(), scope.projectId(), scope.sessionId(),
            RELEASE_ID, RELEASE_VERSION, candidateId, ENVIRONMENT,
            captured.sourceRevision(), captured.asOf(),
            captured.candidateArtifactId(), captured.candidateArtifactHash(),
            captured.qualityArtifactId(), captured.qualityArtifactHash(), sourceRuns);
    }

    long count(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            try (var result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("count query returned no row");
                return result.getLong(1);
            }
        }
    }

    String scalar(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, parameters);
            try (var result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("scalar query returned no row");
                return result.getString(1);
            }
        }
    }

    private void insertRun(
        Connection connection,
        Scope scope,
        UUID runId,
        String route,
        String executionKind,
        Instant startedAt,
        String idempotencyKey,
        String createdBy
    ) throws Exception {
        String emptyHash = sha256("{}");
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id, route_journey,
                    route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                    runtime_profile_json, idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, started_at,
                    execution_kind)
                VALUES (?, ?, ?, ?, ?, 1, ?, 1, ?, ?, '{}', 'DETERMINISTIC',
                        'j7-operational-fixture-v1', ?, '{}', ?, ?, '{}', ?, ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, runId);
            statement.setObject(index++, scope.workspaceId());
            statement.setObject(index++, scope.boardId());
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, route);
            statement.setString(index++, "fixture." + route.toLowerCase().replace('_', '-'));
            statement.setString(index++, sha256("definition:" + route));
            statement.setString(index++, emptyHash);
            statement.setString(index++, emptyHash);
            statement.setString(index++, idempotencyKey);
            statement.setString(index++, emptyHash);
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setString(index++, createdBy);
            statement.setTimestamp(index++, Timestamp.from(startedAt));
            statement.setString(index, executionKind);
            statement.executeUpdate();
        }
    }

    private void insertTask(
        Connection connection,
        UUID boardId,
        UUID taskId,
        String status,
        String worker,
        String input,
        long fencingToken,
        String traceId
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id)
                VALUES (?, ?, ?, ?, 'TASK_WORKER', ?, 0, ?, ?)
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, boardId);
            statement.setString(3, status);
            statement.setString(4, worker);
            statement.setString(5, input);
            statement.setLong(6, fencingToken);
            statement.setString(7, traceId);
            statement.executeUpdate();
        }
    }

    private void insertStep(
        Connection connection,
        UUID runId,
        UUID stepId,
        UUID taskId,
        String stepKey,
        String capabilityId,
        String input,
        String inputHash,
        Instant createdAt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id,
                    capability_version, capability_type, assigned_agent,
                    capability_profile, input_payload_json, input_hash, trace_id, created_at)
                VALUES (?, ?, ?, ?, ?, '1', 'TOOL_AGENT', 'j7-operational-worker',
                        'TASK_WORKER', ?, ?, ?, ?)
                """)) {
            statement.setObject(1, stepId);
            statement.setObject(2, runId);
            statement.setString(3, stepKey);
            statement.setObject(4, taskId);
            statement.setString(5, capabilityId);
            statement.setString(6, input);
            statement.setString(7, inputHash);
            statement.setString(8, "j7-step:" + stepId);
            statement.setTimestamp(9, Timestamp.from(createdAt));
            statement.executeUpdate();
        }
    }

    private void insertArtifact(
        Connection connection,
        Scope scope,
        UUID runId,
        UUID stepId,
        UUID taskId,
        Artifact artifact,
        Instant createdAt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_execution_artifacts(
                    artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                    tenant_id, project_id, session_id, artifact_type, content_hash,
                    content_size, payload_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, artifact.id());
            statement.setObject(2, scope.workspaceId());
            statement.setObject(3, scope.boardId());
            statement.setObject(4, runId);
            statement.setObject(5, stepId);
            statement.setObject(6, taskId);
            statement.setString(7, scope.tenantId());
            statement.setObject(8, scope.projectId());
            statement.setObject(9, scope.sessionId());
            statement.setString(10, artifact.type());
            statement.setString(11, artifact.hash());
            statement.setLong(12, artifact.size());
            statement.setString(13, artifact.payload());
            statement.setTimestamp(14, Timestamp.from(createdAt));
            statement.executeUpdate();
        }
    }

    private Map<String, Map<String, Object>> sourceArtifactValues(
        JourneySource source,
        Scope scope,
        Instant startedAt,
        EvidenceProfile profile
    ) throws Exception {
        return switch (source) {
            case J1_REQUIREMENTS -> j1ArtifactValues(scope, startedAt);
            case J2_REGRESSION -> j2ArtifactValues(scope, startedAt, profile);
            case J3_DEFECT_RETEST -> j3ArtifactValues(scope, startedAt);
            case J4_EXPLORATORY_UI -> j4ArtifactValues(scope, startedAt);
            case J5_SECURITY -> j5ArtifactValues(scope, startedAt, profile);
            case J6_TEST_DATA -> j6ArtifactValues(scope, startedAt);
        };
    }

    private Map<String, Map<String, Object>> j1ArtifactValues(
        Scope scope,
        Instant startedAt
    ) throws Exception {
        UUID requirementId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID candidateCaseId = UUID.randomUUID();
        Map<String, Object> coverage = linkedMap(
            "schemaVersion", "j1-coverage-matrix-v2",
            "requirementId", requirementId,
            "risks", List.of(),
            "plan", linkedMap(
                "planId", planId,
                "requirementId", requirementId,
                "coverageTargets", List.of(linkedMap(
                    "type", "ACCEPTANCE_CRITERION",
                    "referenceId", "AC-1",
                    "depth", "NORMAL",
                    "reason", "Проверить основной критерий приёмки")),
                "assumptions", List.of(),
                "exclusions", List.of(),
                "strategy", "Точный набор проверок требования"),
            "rows", List.of(linkedMap(
                "targetType", "ACCEPTANCE_CRITERION",
                "referenceId", "AC-1",
                "candidateCaseIds", List.of(candidateCaseId))),
            "evidenceHash", "0".repeat(64));
        coverage.put("evidenceHash", canonicalHashWithoutField(coverage, "evidenceHash"));

        Map<String, Object> publication = linkedMap(
            "schemaVersion", "j1-tms-publish-receipt-v2",
            "requirementId", requirementId,
            "coverageEvidenceHash", coverage.get("evidenceHash"),
            "coverageCandidateCaseIds", List.of(candidateCaseId),
            "candidatesHash", proofHash(scope, startedAt, "j1-candidates"),
            "changeSetHash", proofHash(scope, startedAt, "j1-change-set"),
            "reviewEvidenceHash", proofHash(scope, startedAt, "j1-review"),
            "changeOperations", List.of(linkedMap(
                "candidateCaseId", candidateCaseId,
                "action", "CREATE",
                "targetTmsCaseId", "",
                "reason", "Создать подтверждённый тест-кейс")),
            "skippedDuplicateBindings", List.of(),
            "receipt", linkedMap(
                "receiptId", UUID.randomUUID(),
                "publicationId", UUID.randomUUID(),
                "journeyId", UUID.randomUUID(),
                "changeSetId", UUID.randomUUID(),
                "idempotencyKey", "j1-publish-" + requirementId,
                "requestHash", proofHash(scope, startedAt, "j1-request"),
                "serverId", "local-tms",
                "serverReceiptId", "receipt-" + requirementId,
                "publishedCases", List.of(linkedMap(
                    "candidateCaseId", candidateCaseId,
                    "action", "CREATE",
                    "remoteCaseId", "TC-" + candidateCaseId,
                    "remoteRevision", "1")),
                "confirmedAt", startedAt.toString()));
        return Map.of(
            "j1.coverage-matrix", coverage,
            "j1.tms-publish-receipt", publication);
    }

    private Map<String, Map<String, Object>> j2ArtifactValues(
        Scope scope,
        Instant startedAt,
        EvidenceProfile profile
    ) throws Exception {
        UUID journeyId = UUID.randomUUID();
        String assessmentHash = proofHash(scope, startedAt, "j2-assessment");
        String diffHash = proofHash(scope, startedAt, "j2-diff");
        String impactHash = proofHash(scope, startedAt, "j2-impact");
        String affectedHash = proofHash(scope, startedAt, "j2-affected");
        String selectedHash = proofHash(scope, startedAt, "j2-selected");
        String planHash = proofHash(scope, startedAt, "j2-plan");
        String bindingHash = proofHash(scope, startedAt, "j2-binding");
        String evaluationStatus = profile == EvidenceProfile.NOT_EVALUATED
            ? "NOT_EVALUATED" : "PASSED";
        Map<String, Object> plan = linkedMap(
            "schemaVersion", "j2-regression-plan-v1",
            "assessment", linkedMap(
                "journeyId", journeyId,
                "workspaceId", scope.workspaceId(),
                "assessmentHash", assessmentHash,
                "diff", linkedMap(
                    "snapshotHash", diffHash,
                    "base", linkedMap("commitHash", BASE_REVISION),
                    "head", linkedMap("commitHash", SOURCE_REVISION)),
                "impact", linkedMap("impactHash", impactHash),
                "affectedTests", linkedMap("testSetHash", affectedHash),
                "plan", linkedMap(
                    "diffSnapshotHash", diffHash,
                    "impactHash", impactHash,
                    "affectedTestSetHash", affectedHash,
                    "selectedTestSetHash", selectedHash,
                    "planHash", planHash,
                    "status", "READY",
                    "selectedTests", List.of(linkedMap("testId", "regression-T-1"))),
                "evaluation", linkedMap(
                    "status", evaluationStatus,
                    "evaluationHash", proofHash(scope, startedAt, "j2-evaluation"),
                    "recall", linkedMap("evaluated", true, "basisPoints", 9_500),
                    "precision", linkedMap("evaluated", true, "basisPoints", 8_000),
                    "targetRecallBasisPoints", 9_000,
                    "targetPrecisionBasisPoints", 7_000)));
        Map<String, Object> receipt = linkedMap(
            "schemaVersion", "j2-ci-run-receipt-v1",
            "receipt", linkedMap(
                "receiptId", UUID.randomUUID(),
                "journeyId", journeyId,
                "handle", linkedMap("requestBindingHash", bindingHash),
                "binding", linkedMap(
                    "workspaceId", scope.workspaceId(),
                    "diffSnapshotHash", diffHash,
                    "baseCommit", BASE_REVISION,
                    "headCommit", SOURCE_REVISION,
                    "assessmentHash", assessmentHash,
                    "regressionPlanHash", planHash,
                    "selectedTestSetHash", selectedHash,
                    "approvalTargetHash", proofHash(scope, startedAt, "j2-approval-target"),
                    "approvalHash", proofHash(scope, startedAt, "j2-approval"),
                    "ciConfigurationHash", proofHash(scope, startedAt, "j2-ci-config"),
                    "bindingHash", bindingHash),
                "outcome", "SUCCEEDED",
                "exitCode", 0,
                "resultDigest", proofHash(scope, startedAt, "j2-result"),
                "receiptHash", proofHash(scope, startedAt, "j2-receipt"),
                "executedTestIds", List.of("regression-T-1")));
        return Map.of(
            "j2.regression-plan", plan,
            "j2.ci-run-receipt", receipt);
    }

    private Map<String, Map<String, Object>> j3ArtifactValues(
        Scope scope,
        Instant startedAt
    ) throws Exception {
        UUID journeyId = UUID.randomUUID();
        String originalReceiptHash = proofHash(scope, startedAt, "j3-original-receipt");
        Map<String, Object> originalRun = linkedMap(
            "receiptHash", originalReceiptHash,
            "binding", linkedMap("commitHash", BASE_REVISION));
        Map<String, Object> analysis = linkedMap(
            "analysisHash", proofHash(scope, startedAt, "j3-analysis"),
            "originalRunReceiptHash", originalReceiptHash,
            "status", "READY",
            "rootCause", linkedMap(
                "status", "ESTABLISHED",
                "cause", "PRODUCT_CODE",
                "confidenceBasisPoints", 9_000));
        Map<String, Object> exactScope = tenantProjectWorkspace(scope);
        Map<String, Object> root = linkedMap(
            "schemaVersion", "j3-root-cause-snapshot-v1",
            "snapshot", linkedMap(
                "journeyId", journeyId,
                "scope", exactScope,
                "stage", "ANALYZED",
                "snapshotHash", proofHash(scope, startedAt, "j3-root-snapshot"),
                "originalRun", originalRun,
                "analysis", analysis));
        String defectReceiptHash = proofHash(scope, startedAt, "j3-defect-receipt");
        Map<String, Object> retest = linkedMap(
            "schemaVersion", "j3-retest-receipt-snapshot-v1",
            "snapshot", linkedMap(
                "journeyId", journeyId,
                "scope", exactScope,
                "stage", "RETEST_PASSED",
                "snapshotHash", proofHash(scope, startedAt, "j3-retest-snapshot"),
                "originalRun", originalRun,
                "analysis", analysis,
                "defectReceipt", linkedMap("receiptHash", defectReceiptHash),
                "retestReceipt", linkedMap(
                    "status", "PASSED",
                    "fixedCommitHash", SOURCE_REVISION,
                    "defectReceiptHash", defectReceiptHash,
                    "receiptHash", proofHash(scope, startedAt, "j3-retest-receipt"),
                    "runReceipt", linkedMap(
                        "receiptHash", proofHash(scope, startedAt, "j3-run-receipt"),
                        "binding", linkedMap(
                            "commitHash", SOURCE_REVISION,
                            "sourceHash", defectReceiptHash),
                        "outcome", "PASSED",
                        "exitCode", 0))));
        return Map.of(
            "j3.root-cause", root,
            "j3.retest-receipt", retest);
    }

    private Map<String, Map<String, Object>> j4ArtifactValues(
        Scope scope,
        Instant startedAt
    ) throws Exception {
        String runHash = proofHash(scope, startedAt, "j4-run");
        String traceHash = proofHash(scope, startedAt, "j4-trace");
        UUID packageId = UUID.randomUUID();
        UUID journeyId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID findingId = UUID.randomUUID();
        UUID actionId = UUID.randomUUID();
        UUID browserArtifactId = UUID.randomUUID();
        String packageHash = proofHash(scope, startedAt, "j4-package");
        String textScannerHash = proofHash(scope, startedAt, "j4-text-scanner");
        Map<String, Object> browser = linkedMap(
            "schemaVersion", "j4-browser-artifacts-v2",
            "deploymentRevision", SOURCE_REVISION,
            "deploymentEvidenceHash", proofHash(scope, startedAt, "j4-deployment"),
            "runHash", runHash,
            "traceHash", traceHash,
            "artifacts", List.of(linkedMap(
                "artifactId", browserArtifactId,
                "kind", "SCREENSHOT",
                "safeStorageRef", "artifact://sanitized/j4-" + runId,
                "sourceHash", proofHash(scope, startedAt, "j4-screen-source"),
                "safeContentHash", proofHash(scope, startedAt, "j4-screen-source"),
                "byteSize", 512,
                "sanitizationStatus", "CLEAN",
                "scannerReceiptHash", proofHash(scope, startedAt, "j4-scanner"),
                "capturedAt", startedAt.minusSeconds(3).toString())));
        Map<String, Object> taskScope = workspaceTaskScope(scope);
        Map<String, Object> findings = linkedMap(
            "schemaVersion", "j4-reviewed-findings-v2",
            "deploymentRevision", SOURCE_REVISION,
            "deploymentEvidenceHash", proofHash(scope, startedAt, "j4-deployment"),
            "findings", linkedMap(
                "packageId", packageId,
                "journeyId", journeyId,
                "runId", runId,
                "packageHash", packageHash,
                "runHash", runHash,
                "traceHash", traceHash,
                "state", "REVIEW_REQUIRED",
                "scope", taskScope,
                "findings", List.of(linkedMap(
                    "findingId", findingId,
                    "severity", "LOW",
                    "title", sanitizedText("Наблюдение интерфейса", textScannerHash),
                    "observed", sanitizedText("Фактическое состояние проверено", textScannerHash),
                    "expected", sanitizedText("Ожидаемое состояние подтверждено", textScannerHash),
                    "reproductionActionIds", List.of(actionId),
                    "evidenceArtifactIds", List.of(browserArtifactId))),
                "createdAt", startedAt.minusSeconds(2).toString(),
                "idempotencyKey", "j4-package-" + packageId),
            "review", linkedMap(
                "claim", linkedMap(
                    "reviewId", UUID.randomUUID(),
                    "packageId", packageId,
                    "journeyId", journeyId,
                    "runId", runId,
                    "packageHash", packageHash,
                    "runHash", runHash,
                    "scope", taskScope,
                    "reviewerSubject", "qa-lead-j4",
                    "items", List.of(linkedMap(
                        "findingId", findingId,
                        "verdict", "REJECTED",
                        "reproducedByHuman", false,
                        "note", sanitizedText("Ложное срабатывание отклонено", textScannerHash))),
                    "reviewedAt", startedAt.minusSeconds(1).toString(),
                    "serverReceiptId", "j4-review-" + packageId,
                    "serverReceiptHash", proofHash(scope, startedAt, "j4-review-server")),
                "verifierId", "j4-human-review-verifier-v1",
                "verifiedAt", startedAt.toString(),
                "reviewHash", proofHash(scope, startedAt, "j4-review"),
                "idempotencyKey", "j4-reviewed-" + packageId));
        return Map.of(
            "j4.browser-artifacts", browser,
            "j4.findings", findings);
    }

    private Map<String, Object> sanitizedText(String value, String scannerHash) {
        return linkedMap(
            "value", value,
            "status", "CLEAN",
            "scannerReceiptHash", scannerHash);
    }

    private Map<String, Map<String, Object>> j5ArtifactValues(
        Scope scope,
        Instant startedAt,
        EvidenceProfile profile
    ) throws Exception {
        boolean failed = profile == EvidenceProfile.NO_GO;
        String planHash = proofHash(scope, startedAt, "j5-plan");
        String receiptHash = proofHash(scope, startedAt, "j5-receipt");
        String sourceBundleHash = proofHash(scope, startedAt, "j5-source-bundle");
        String firstFile = proofHash(scope, startedAt, "j5-file-1");
        String secondFile = proofHash(scope, startedAt, "j5-file-2");
        List<Map<String, Object>> findings = failed
            ? List.of(linkedMap(
                "findingId", UUID.randomUUID(),
                "certainty", "CONFIRMED",
                "severity", "CRITICAL"))
            : List.of();
        Map<String, Object> assessment = linkedMap(
            "planHash", planHash,
            "executionReceiptHash", receiptHash,
            "assessmentHash", proofHash(scope, startedAt, "j5-assessment"),
            "assessedAt", startedAt.toString(),
            "status", failed ? "FAILED" : "PASSED",
            "confirmedCriticalRuleCount", 1,
            "coveredConfirmedCriticalRuleCount", 1,
            "executedScenarioCount", 1,
            "plannedScenarioCount", 1,
            "findings", findings,
            "uncoveredRuleIds", List.of());
        Map<String, Object> result = linkedMap(
            "scenarioId", "security-scenario-1",
            "status", failed ? "FAILED" : "PASSED");
        Map<String, Object> receipt = linkedMap(
            "receiptHash", receiptHash,
            "resultDigest", proofHash(scope, startedAt, "j5-result"),
            "binding", linkedMap(
                "bindingHash", proofHash(scope, startedAt, "j5-binding"),
                "sourceBundleHash", sourceBundleHash,
                "planHash", planHash,
                "scenarioSetHash", proofHash(scope, startedAt, "j5-scenarios")),
            "outcome", "COMPLETE",
            "executedScenarioIds", List.of("security-scenario-1"),
            "scenarioResults", List.of(result),
            "sastReport", linkedMap(
                "status", "COMPLETE",
                "analyzedFileHashes", List.of(firstFile, secondFile)));
        Map<String, Object> findingsArtifact = linkedMap(
            "schemaVersion", "j5-security-findings-v1",
            "assessment", assessment);
        Map<String, Object> sandbox = linkedMap(
            "schemaVersion", "j5-sandbox-receipt-v1",
            "snapshot", linkedMap(
                "scope", tenantProjectWorkspace(scope),
                "stage", "EXECUTED",
                "snapshotHash", proofHash(scope, startedAt, "j5-snapshot"),
                "sources", linkedMap(
                    "bundleHash", sourceBundleHash,
                    "code", linkedMap(
                        "commitHash", SOURCE_REVISION,
                        "snapshotHash", proofHash(scope, startedAt, "j5-code-snapshot"),
                        "files", List.of(
                            linkedMap("contentHash", firstFile),
                            linkedMap("contentHash", secondFile)))),
                "plan", linkedMap(
                    "planHash", planHash,
                    "scenarios", List.of(linkedMap(
                        "scenarioId", "security-scenario-1"))),
                "executionReceipt", receipt,
                "assessment", assessment),
            "receipt", receipt);
        return Map.of(
            "j5.security-findings", findingsArtifact,
            "j5.security-sandbox-receipt", sandbox);
    }

    private Map<String, Map<String, Object>> j6ArtifactValues(
        Scope scope,
        Instant startedAt
    ) throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID issuanceDocumentId = UUID.randomUUID();
        UUID cleanupDocumentId = UUID.randomUUID();
        String issuanceHash = proofHash(scope, startedAt, "j6-issuance-document");
        String cleanupHash = proofHash(scope, startedAt, "j6-cleanup-document");
        String cleanupReceiptHash = proofHash(scope, startedAt, "j6-cleanup-receipt");
        String manifestHash = proofHash(scope, startedAt, "j6-manifest");
        String contentHash = proofHash(scope, startedAt, "j6-content");
        String storageHash = proofHash(scope, startedAt, "j6-storage");
        Instant issuedAt = startedAt.minusSeconds(300);
        Instant issuanceExpiresAt = startedAt.plusSeconds(300);
        Instant issuanceVerifiedAt = issuedAt.plusSeconds(10);
        Instant cleanedAt = startedAt.minusSeconds(30);
        Instant cleanupVerifiedAt = cleanedAt.plusSeconds(10);
        Instant retentionExpiresAt = startedAt.plusSeconds(600);
        Map<String, Object> lifecycleScope = j6Scope(scope);
        Map<String, Object> issued = linkedMap(
            "envelope", linkedMap(
                "documentId", issuanceDocumentId,
                "lifecycleHash", issuanceHash,
                "scope", lifecycleScope,
                "kind", "ISSUANCE",
                "state", "ISSUED",
                "retentionExpiresAt", retentionExpiresAt.toString(),
                "createdAt", issuedAt.toString()),
            "datasetId", datasetId,
            "manifestHash", manifestHash,
            "contentHash", contentHash,
            "storageHandleHash", storageHash,
            "issuance", linkedMap(
                "status", "PASSED",
                "issuedAt", issuedAt.toString(),
                "expiresAt", issuanceExpiresAt.toString()),
            "issuanceVerification", linkedMap(
                "kind", "ISSUANCE",
                "verdict", "VERIFIED",
                "verifiedAt", issuanceVerifiedAt.toString(),
                "expiresAt", issuanceExpiresAt.toString()));
        Map<String, Object> issuedArtifact = linkedMap(
            "schemaVersion", "j6-issuance-receipt-v1",
            "provisionArtifact", linkedMap(
                "schemaVersion", "j6-provision-receipt-v1",
                "provision", linkedMap("datasetId", datasetId)),
            "issued", issued);
        Map<String, Object> cleanupRecord = linkedMap(
            "envelope", linkedMap(
                "documentId", cleanupDocumentId,
                "lifecycleHash", cleanupHash,
                "scope", lifecycleScope,
                "kind", "CLEANUP",
                "state", "CLEANED",
                "retentionExpiresAt", retentionExpiresAt.toString(),
                "createdAt", cleanedAt.toString(),
                "privacyStatus", "PASSED",
                "constraintsStatus", "PASSED",
                "qualityStatus", "PASSED",
                "cleanupStatus", "DELETED",
                "evidenceReceiptHash", cleanupReceiptHash),
            "datasetId", datasetId,
            "issuanceDocumentId", issuanceDocumentId,
            "issuanceHash", issuanceHash,
            "manifestHash", manifestHash,
            "contentHash", contentHash,
            "storageHandleHash", storageHash,
            "cleanup", linkedMap(
                "datasetId", datasetId,
                "manifestHash", manifestHash,
                "contentHash", contentHash,
                "storageHandleHash", storageHash,
                "status", "DELETED",
                "residualScanStatus", "PASSED",
                "deletedObjectCount", 2,
                "cleanedAt", cleanedAt.toString()),
            "cleanupVerification", linkedMap(
                "kind", "CLEANUP",
                "verdict", "VERIFIED",
                "receiptHash", cleanupReceiptHash,
                "verifiedAt", cleanupVerifiedAt.toString(),
                "expiresAt", retentionExpiresAt.toString()));
        Map<String, Object> cleanupArtifact = linkedMap(
            "schemaVersion", "j6-cleanup-receipt-v1",
            "issuedArtifact", issuedArtifact,
            "cleanup", cleanupRecord);
        Map<String, Object> decision = linkedMap(
            "schemaVersion", "j6-lifecycle-decision-v1",
            "cleanupArtifact", cleanupArtifact,
            "decision", linkedMap(
                "envelope", linkedMap(
                    "scope", lifecycleScope,
                    "kind", "DECISION",
                    "state", "SUCCEEDED",
                    "cleanupStatus", "DELETED",
                    "previousHash", cleanupHash,
                    "retentionExpiresAt", retentionExpiresAt.toString(),
                    "createdAt", startedAt.toString()),
                "status", "SUCCEEDED",
                "reasons", List.of(),
                "latestDocumentId", cleanupDocumentId,
                "latestDocumentHash", cleanupHash,
                "evaluatedAt", startedAt.toString()));
        return Map.of(
            "j6.cleanup-receipt", cleanupArtifact,
            "j6.lifecycle-decision", decision);
    }

    private Map<String, Object> tenantProjectWorkspace(Scope scope) {
        return linkedMap(
            "tenantId", scope.tenantId(),
            "projectId", scope.projectId(),
            "workspaceId", scope.workspaceId());
    }

    private Map<String, Object> workspaceTaskScope(Scope scope) {
        return linkedMap(
            "workspaceId", scope.workspaceId(),
            "taskBoardId", scope.boardId(),
            "taskId", scope.rootTaskId());
    }

    private Map<String, Object> j6Scope(Scope scope) {
        Map<String, Object> result = tenantProjectWorkspace(scope);
        result.put("taskBoardId", scope.boardId());
        result.put("taskId", scope.rootTaskId());
        result.put("sessionId", scope.sessionId());
        return result;
    }

    private String proofHash(Scope scope, Instant startedAt, String label) throws Exception {
        return sha256(label + "|" + scope.workspaceId() + "|" + startedAt);
    }

    private String canonicalHashWithoutField(
        Map<String, Object> value,
        String field
    ) throws Exception {
        ObjectMapper canonical = mapper.copy()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        JsonNode tree = canonical.valueToTree(value);
        @SuppressWarnings("unchecked")
        Map<String, Object> material = canonical.convertValue(tree, LinkedHashMap.class);
        if (material.remove(field) == null) {
            throw new IllegalArgumentException("В доказательстве нет поля для вычисления хеша");
        }
        return sha256(canonical.writeValueAsString(material));
    }

    private Artifact artifact(String type, Map<String, Object> value) throws Exception {
        String payload = json(value);
        return new Artifact(
            UUID.randomUUID(), type, payload, sha256(payload),
            payload.getBytes(StandardCharsets.UTF_8).length);
    }

    private String json(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private String workspaceVerificationEvidenceHash(
        UUID receiptId,
        Scope scope,
        UUID runId,
        UUID stepId,
        UUID taskId,
        String capabilityId,
        String inputHash,
        String outputHash,
        List<Artifact> artifacts
    ) throws Exception {
        return sha256(String.join("|",
            WORKSPACE_RECEIPT_VERIFIER,
            capabilityId + "@1",
            receiptId.toString(),
            scope.workspaceId().toString(),
            scope.boardId().toString(),
            runId.toString(),
            stepId.toString(),
            taskId.toString(),
            scope.tenantId(),
            scope.projectId().toString(),
            scope.sessionId().toString(),
            inputHash,
            outputHash,
            artifacts.stream()
                .map(value -> value.id() + ":" + value.hash())
                .reduce((left, right) -> left + "," + right)
                .orElse("")));
    }

    private LinkedHashMap<String, Object> linkedMap(Object... entries) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            result.put((String) entries[index], entries[index + 1]);
        }
        return result;
    }

    private String sha256(String value) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private void bind(PreparedStatement statement, Object... parameters) throws SQLException {
        for (int index = 0; index < parameters.length; index++) {
            statement.setObject(index + 1, parameters[index]);
        }
    }

    private static Map<JourneySource, SourceSpec> sourceSpecs() {
        Map<JourneySource, SourceSpec> result = new EnumMap<>(JourneySource.class);
        result.put(JourneySource.J1_REQUIREMENTS, new SourceSpec(
            "J1_REQUIREMENTS_TO_TESTS", "verify-requirements", "qa.tests.review",
            List.of("j1.coverage-matrix", "j1.tms-publish-receipt")));
        result.put(JourneySource.J2_REGRESSION, new SourceSpec(
            "J2_IMPACT_REGRESSION", "resolve-diff", "qa.regression.plan",
            List.of("j2.regression-plan", "j2.ci-run-receipt")));
        result.put(JourneySource.J3_DEFECT_RETEST, new SourceSpec(
            "J3_FAILURE_TRIAGE", "verify-retest", "qa.retest.run",
            List.of("j3.root-cause", "j3.retest-receipt")));
        result.put(JourneySource.J4_EXPLORATORY_UI, new SourceSpec(
            "J4_EXPLORATORY_UI", "verify-exploration", "qa.ui.finding-review",
            List.of("j4.browser-artifacts", "j4.findings")));
        result.put(JourneySource.J5_SECURITY, new SourceSpec(
            "J5_SECURITY_REVIEW", "verify-security", "qa.security.sandbox-run",
            List.of("j5.security-findings", "j5.security-sandbox-receipt")));
        result.put(JourneySource.J6_TEST_DATA, new SourceSpec(
            "J6_TEST_DATA", "verify-test-data", "qa.test-data.assess",
            List.of("j6.lifecycle-decision", "j6.cleanup-receipt")));
        return Map.copyOf(result);
    }

    record Scope(
        UUID workspaceId,
        UUID boardId,
        UUID rootTaskId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
    }

    record ReleaseRun(
        UUID runId,
        UUID scopeStepId,
        UUID scopeTaskId,
        UUID decisionStepId,
        UUID decisionTaskId,
        UUID publicationStepId,
        UUID publicationTaskId,
        UUID candidateArtifactId,
        String candidateArtifactHash,
        UUID evidenceArtifactId,
        String evidenceArtifactHash,
        String requestedBy
    ) {
    }

    record CapturedSelectionContext(
        UUID captureId,
        String sourceRevision,
        Instant asOf,
        UUID candidateArtifactId,
        String candidateArtifactHash,
        UUID qualityArtifactId,
        String qualityArtifactHash,
        Map<JourneySource, UUID> sourceRuns
    ) {
    }

    private record CaptureIds(
        UUID captureId,
        UUID runId,
        UUID candidateStepId,
        UUID candidateTaskId,
        UUID candidateArtifactId,
        UUID candidateReceiptId,
        UUID candidateEvidenceId,
        UUID qualityStepId,
        UUID qualityTaskId,
        UUID qualityArtifactId,
        UUID qualityReceiptId,
        UUID qualityEvidenceId
    ) {
        private static CaptureIds fresh() {
            return new CaptureIds(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        }
    }

    private record ChangeSetProof(
        UUID artifactId,
        UUID evidenceId,
        String contentHash,
        Instant verifiedAt
    ) {
    }

    private record SourceSpec(
        String route,
        String stepKey,
        String capabilityId,
        List<String> artifactTypes
    ) {
    }

    enum SourceReceiptMutation {
        NONE,
        FOREIGN_SESSION,
        VERIFIER_MISMATCH,
        EVIDENCE_HASH_MISMATCH,
        INVALID_VERIFICATION_ID
    }

    enum EvidenceProfile {
        PASS,
        NO_GO,
        NOT_EVALUATED
    }

    private record Artifact(UUID id, String type, String payload, String hash, long size) {
    }
}
