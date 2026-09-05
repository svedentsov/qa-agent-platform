package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionSnapshotHasher;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantHashing;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Testcontainers
class WorkspaceJourneyParentArtifactReaderPostgresTest {

    private static final UUID BOARD_ID = id("board");
    private static final UUID WORKSPACE_ID = id("workspace");
    private static final UUID PROJECT_ID = id("project");
    private static final UUID SESSION_ID = id("session");
    private static final Scope SCOPE = new Scope("tenant-a", PROJECT_ID, SESSION_ID);
    private static final String HASH = "a".repeat(64);
    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    @Timeout(90)
    void rereadsOnlyExactVerifiedParentReceiptAndArtifactProvenance() throws Exception {
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            apply(connection, "V363__Create_requirement_to_tests_journey.sql");
            apply(connection, "V375__Bind_qa_assistant_to_workspace_execution.sql");
            apply(connection, "V379__Bind_j1_verified_context_and_change_set_approval.sql");
            seedBoardAndWorkspace(connection);
        }

        Scenario valid;
        Scenario missing;
        Scenario receiptDigestTamper;
        Scenario receiptBodyTamper;
        Scenario claimHashTamper;
        Scenario artifactScopeTamper;
        try (Connection connection = connection()) {
            valid = seedScenario(connection, "valid", Mode.VALID);
            missing = seedScenario(connection, "missing", Mode.MISSING_RECEIPT);
            receiptDigestTamper = seedScenario(
                    connection, "receipt-digest", Mode.RECEIPT_DIGEST_TAMPER);
            receiptBodyTamper = seedScenario(
                    connection, "receipt-body", Mode.RECEIPT_BODY_TAMPER);
            claimHashTamper = seedScenario(
                    connection, "claim-hash", Mode.CLAIM_HASH_TAMPER);
            artifactScopeTamper = seedScenario(
                    connection, "artifact-scope", Mode.ARTIFACT_SCOPE_TAMPER);
        }

        DatabaseClient database = databaseClient();
        WorkspaceJourneyParentArtifactReader reader = new WorkspaceJourneyParentArtifactReader(
                database, new WorkspaceExecutionArtifactStore(database), mapper);

        Command attached = reader.attach(valid.command()).block(WAIT);
        assertThat(attached).isNotNull();
        assertThat(attached.parentArtifacts().references()).singleElement().satisfies(reference -> {
            assertThat(reference.artifactId()).isEqualTo(valid.artifactId());
            assertThat(reference.parentStepId()).isEqualTo(valid.parentStepId());
            assertThat(reference.parentTaskId()).isEqualTo(valid.parentTaskId());
            assertThat(reference.receiptId()).isEqualTo(valid.receiptId());
            assertThat(reference.receiptVerifierId()).isEqualTo("workspace-receipt-verifier-v1");
            assertThat(reference.verificationId()).isEqualTo("artifact-ledger-v1");
        });
        assertThat(attached.parentArtifacts().setHash()).matches("[0-9a-f]{64}");

        assertRejected(reader, missing, "WORKSPACE_JOURNEY_PARENT_RECEIPT_MISSING");
        assertRejected(reader, receiptDigestTamper, "WORKSPACE_JOURNEY_PARENT_RECEIPT_INVALID");
        assertRejected(reader, receiptBodyTamper,
                "WORKSPACE_JOURNEY_PARENT_RECEIPT_PROVENANCE_INVALID");
        assertRejected(reader, claimHashTamper,
                "WORKSPACE_JOURNEY_PARENT_ARTIFACT_PROVENANCE_INVALID");
        assertRejected(reader, artifactScopeTamper,
                "WORKSPACE_JOURNEY_PARENT_ARTIFACT_PROVENANCE_INVALID");

        assertServerAuthoritativeBinding(database, valid, missing);
    }

    private void assertServerAuthoritativeBinding(
            DatabaseClient database,
            Scenario bound,
            Scenario unbound
    ) throws Exception {
        com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope
                assistantScope = new com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope(
                SCOPE.tenantId(), SCOPE.projectId(), SCOPE.sessionId(), WORKSPACE_ID);
        List<String> steps = List.of("J1-1");
        RunBinding unsigned = new RunBinding(
                assistantScope.scopeHash(), QaIntent.J1_REQUIREMENTS_TO_TESTS,
                "1".repeat(64), "2".repeat(64),
                QaAssistantHashing.stepSetHash(steps), "0".repeat(64));
        RunBinding binding = new RunBinding(
                unsigned.scopeHash(), unsigned.intent(), unsigned.planHash(),
                unsigned.approvalHash(), unsigned.stepSetHash(),
                QaAssistantHashing.bindingHash(unsigned));
        String artifactHash = "3".repeat(64);
        EvidenceRef evidence = new EvidenceRef(
                id("authority:evidence"), assistantScope.scopeHash(), EvidenceKind.CONTEXT,
                artifactHash, EvidenceIntegrity.VERIFIED, "workspace-evidence-receipt",
                "authority-subject", Instant.parse("2026-07-12T09:59:00Z"));
        VerifiedContext context = new VerifiedContext(
                ContextKind.REQUIREMENT_SNAPSHOT, bound.artifactId().toString(),
                "qa.context.requirement-snapshot", 1, artifactHash, evidence);
        StartRunRequest request = new StartRunRequest(
                id("authority:assistant-run"), "authority-binding-exact", assistantScope,
                binding, steps, List.of(context), Instant.parse("2026-07-12T10:01:00Z"));
        WorkspaceQaJourneyAuthorityCodec codec = new WorkspaceQaJourneyAuthorityCodec(mapper);
        var expected = codec.authority(request);
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO agent_qa_assistant_run_bindings(
                        assistant_run_id, workspace_run_id, workspace_id,
                        tenant_id, project_id, session_id, idempotency_key,
                        scope_hash, intent, plan_hash, approval_hash, step_set_hash,
                        binding_hash, ordered_step_codes_json,
                        verified_context_json, verified_context_hash, acceptance_hash,
                        requested_at, accepted_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
            statement.setObject(1, request.runId());
            statement.setObject(2, bound.command().runId());
            statement.setObject(3, WORKSPACE_ID);
            statement.setString(4, SCOPE.tenantId());
            statement.setObject(5, PROJECT_ID);
            statement.setObject(6, SESSION_ID);
            statement.setString(7, request.idempotencyKey());
            statement.setString(8, binding.scopeHash());
            statement.setString(9, binding.intent().name());
            statement.setString(10, binding.planHash());
            statement.setString(11, binding.approvalHash());
            statement.setString(12, binding.stepSetHash());
            statement.setString(13, binding.bindingHash());
            statement.setString(14, mapper.writeValueAsString(steps));
            statement.setString(15, codec.writeContext(request.verifiedContext()));
            statement.setString(16, QaAssistantHashing.verifiedContextHash(
                    request.verifiedContext()));
            statement.setString(17, "4".repeat(64));
            statement.setObject(18, OffsetDateTime.ofInstant(
                    request.requestedAt(), ZoneOffset.UTC));
            statement.setObject(19, OffsetDateTime.ofInstant(
                    request.requestedAt(), ZoneOffset.UTC));
            statement.executeUpdate();
        }
        WorkspaceJourneyAuthorityReader authorityReader =
                new WorkspaceJourneyAuthorityReader(database, mapper);
        Command trusted = copyWithAuthority(bound.command(), expected);
        assertThat(authorityReader.attach(trusted).block(WAIT).authority())
                .contains(expected);

        var tampered = new com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority(
                expected.scopeHash(), "9".repeat(64), expected.bindingHash(),
                expected.contextReferences());
        assertThatThrownBy(() -> authorityReader.attach(
                copyWithAuthority(bound.command(), tampered)).block(WAIT))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WORKSPACE_JOURNEY_AUTHORITY_ENVELOPE_MISMATCH");
        assertThatThrownBy(() -> authorityReader.attach(
                copyWithAuthority(unbound.command(), expected)).block(WAIT))
                .isInstanceOf(SecurityException.class)
                .hasMessage("WORKSPACE_JOURNEY_AUTHORITY_BINDING_MISSING");
        assertThat(authorityReader.attach(unbound.command()).block(WAIT).authority()).isEmpty();
    }

    private Command copyWithAuthority(
            Command command,
            com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority authority
    ) {
        return new Command(
                command.workspaceId(), command.runId(), command.stepId(), command.stepKey(),
                command.binding(), command.scope(), Optional.of(authority),
                command.parentArtifacts(), command.inputHash(), command.input(),
                command.expectedArtifacts(), command.requiredChecks());
    }

    private void assertRejected(
            WorkspaceJourneyParentArtifactReader reader,
            Scenario scenario,
            String code
    ) {
        assertThatThrownBy(() -> reader.attach(scenario.command()).block(WAIT))
                .isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class)
                .hasMessage(code);
    }

    private Scenario seedScenario(Connection connection, String name, Mode mode) throws Exception {
        UUID runId = id(name + ":run");
        UUID parentStepId = id(name + ":parent-step");
        UUID childStepId = id(name + ":child-step");
        UUID parentTaskId = id(name + ":parent-task");
        UUID childTaskId = id(name + ":child-task");
        UUID artifactId = id(name + ":artifact");
        UUID receiptId = id(name + ":receipt");
        insertRun(connection, runId, name);
        insertTask(connection, parentTaskId, "SUCCEEDED");
        insertTask(connection, childTaskId, "QUEUED");
        insertStep(connection, runId, parentStepId, parentTaskId, "parent");
        insertStep(connection, runId, childStepId, childTaskId, "child");
        try (PreparedStatement dependency = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_step_dependencies(
                    run_id, step_id, depends_on_step_id
                ) VALUES (?, ?, ?)
                """)) {
            dependency.setObject(1, runId);
            dependency.setObject(2, childStepId);
            dependency.setObject(3, parentStepId);
            dependency.executeUpdate();
        }
        if (mode != Mode.MISSING_RECEIPT) {
            String payload = mapper.writeValueAsString(Map.of("scenario", name));
            String contentHash = WorkspaceExecutionSnapshotHasher.sha256(payload);
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            Instant verifiedAt = Instant.parse("2026-07-12T10:00:00Z");
            String artifactTenant = mode == Mode.ARTIFACT_SCOPE_TAMPER
                    ? "tenant-other" : SCOPE.tenantId();
            try (PreparedStatement artifact = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_execution_artifacts(
                        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                        tenant_id, project_id, session_id, artifact_type,
                        content_hash, content_size, payload_json, created_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                artifact.setObject(1, artifactId);
                artifact.setObject(2, WORKSPACE_ID);
                artifact.setObject(3, BOARD_ID);
                artifact.setObject(4, runId);
                artifact.setObject(5, parentStepId);
                artifact.setObject(6, parentTaskId);
                artifact.setString(7, artifactTenant);
                artifact.setObject(8, PROJECT_ID);
                artifact.setObject(9, SESSION_ID);
                artifact.setString(10, "j1.prepared-change-set");
                artifact.setString(11, contentHash);
                artifact.setLong(12, bytes.length);
                artifact.setString(13, payload);
                artifact.setObject(14, OffsetDateTime.ofInstant(
                        verifiedAt.minusSeconds(1), ZoneOffset.UTC));
                artifact.executeUpdate();
            }
            String claimedHash = mode == Mode.CLAIM_HASH_TAMPER
                    ? "0".repeat(64) : contentHash;
            List<Map<String, Object>> artifacts = List.of(Map.of(
                    "artifactId", artifactId.toString(),
                    "artifactType", "j1.prepared-change-set",
                    "contentHash", claimedHash,
                    "size", bytes.length,
                    "verificationId", "artifact-ledger-v1"));
            String artifactsJson = mapper.writeValueAsString(artifacts);
            Map<String, Object> receipt = new LinkedHashMap<>();
            receipt.put("schemaVersion", "1.0");
            receipt.put("receiptId", receiptId.toString());
            receipt.put("workspaceId", (mode == Mode.RECEIPT_BODY_TAMPER
                    ? id(name + ":foreign-workspace") : WORKSPACE_ID).toString());
            receipt.put("boardId", BOARD_ID.toString());
            receipt.put("runId", runId.toString());
            receipt.put("stepId", parentStepId.toString());
            receipt.put("taskId", parentTaskId.toString());
            receipt.put("tenantId", SCOPE.tenantId());
            receipt.put("projectId", PROJECT_ID.toString());
            receipt.put("sessionId", SESSION_ID.toString());
            receipt.put("workerId", "worker-1");
            receipt.put("fencingToken", 1L);
            receipt.put("capabilityId", "requirements-analysis");
            receipt.put("capabilityVersion", "1");
            receipt.put("inputHash", HASH);
            receipt.put("outputHash", "b".repeat(64));
            receipt.put("outcome", "SUCCEEDED");
            receipt.put("exitCode", 0);
            receipt.put("artifacts", artifacts);
            receipt.put("verifierId", "workspace-receipt-verifier-v1");
            receipt.put("verificationEvidenceHash", "c".repeat(64));
            receipt.put("verifiedAt", verifiedAt.toString());
            String receiptJson = mapper.writeValueAsString(receipt);
            String receiptDigest = mode == Mode.RECEIPT_DIGEST_TAMPER
                    ? "d".repeat(64)
                    : WorkspaceExecutionSnapshotHasher.sha256(receiptJson);
            insertReceipt(connection, runId, parentStepId, parentTaskId, receiptId,
                    artifactsJson, verifiedAt, receiptDigest, receiptJson);
        }
        Command command = new Command(
                WORKSPACE_ID, runId, childStepId, "child",
                new Binding("requirements-analysis", 1,
                        AgentCapabilityType.SYSTEM_AGENT, "test-executor"),
                SCOPE, Optional.empty(), ParentArtifactSet.exact(List.of()),
                "f".repeat(64), Map.of(), List.of("j1.prepared-change-set"), List.of());
        return new Scenario(command, parentStepId, parentTaskId, artifactId, receiptId);
    }

    private void insertRun(Connection connection, UUID runId, String name) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id, route_journey,
                    route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                    runtime_profile_json, idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by
                ) VALUES (?, ?, ?, ?, 'J1_REQUIREMENTS_TO_TESTS', 1, 'workspace.j1.test', 1,
                    ?, ?, '{}', 'safe', 'fingerprint', ?, '{}', ?, ?, '{}',
                    ?, ?, ?, 'test')
                """)) {
            statement.setObject(1, runId);
            statement.setObject(2, WORKSPACE_ID);
            statement.setObject(3, BOARD_ID);
            statement.setObject(4, id(name + ":route"));
            statement.setString(5, HASH);
            statement.setString(6, HASH);
            statement.setString(7, HASH);
            statement.setString(8, "run:" + name);
            statement.setString(9, HASH);
            statement.setString(10, SCOPE.tenantId());
            statement.setObject(11, PROJECT_ID);
            statement.setObject(12, SESSION_ID);
            statement.executeUpdate();
        }
    }

    private void insertTask(Connection connection, UUID taskId, String status) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile, input_payload
                ) VALUES (?, ?, ?, 'test-agent', 'TASK_WORKER', '{}')
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, BOARD_ID);
            statement.setString(3, status);
            statement.executeUpdate();
        }
    }

    private void insertStep(
            Connection connection,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String stepKey
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id,
                    capability_version, capability_type, assigned_agent,
                    capability_profile, input_payload_json, input_hash
                ) VALUES (?, ?, ?, ?, 'requirements-analysis', '1', 'SYSTEM_AGENT',
                    'test-agent', 'TASK_WORKER', '{}', ?)
                """)) {
            statement.setObject(1, stepId);
            statement.setObject(2, runId);
            statement.setString(3, stepKey);
            statement.setObject(4, taskId);
            statement.setString(5, HASH);
            statement.executeUpdate();
        }
    }

    private void insertReceipt(
            Connection connection,
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID receiptId,
            String artifactsJson,
            Instant verifiedAt,
            String receiptDigest,
            String receiptJson
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id,
                    fencing_token, capability_id, capability_version, input_hash,
                    output_hash, outcome, exit_code, artifacts_json, verifier_id,
                    verification_evidence_hash, verified_at, receipt_digest, receipt_json
                ) VALUES (?, ?, ?, ?, ?, 'worker-1', 1, 'requirements-analysis', '1', ?,
                    ?, 'SUCCEEDED', 0, ?, 'workspace-receipt-verifier-v1', ?, ?, ?, ?)
                """)) {
            statement.setObject(1, receiptId);
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, taskId);
            statement.setObject(5, BOARD_ID);
            statement.setString(6, HASH);
            statement.setString(7, "b".repeat(64));
            statement.setString(8, artifactsJson);
            statement.setString(9, "c".repeat(64));
            statement.setObject(10, OffsetDateTime.ofInstant(verifiedAt, ZoneOffset.UTC));
            statement.setString(11, receiptDigest);
            statement.setString(12, receiptJson);
            statement.executeUpdate();
        }
    }

    private void seedBoardAndWorkspace(Connection connection) throws Exception {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'J1 parent provenance test')
                """)) {
            board.setObject(1, BOARD_ID);
            board.setString(2, SCOPE.tenantId());
            board.setObject(3, PROJECT_ID);
            board.setString(4, WORKSPACE_ID.toString());
            board.setObject(5, SESSION_ID);
            board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, status, repo_root, worktree_path, base_ref,
                    branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by
                ) VALUES (?, ?, 'READY', 'C:/repo', 'C:/repo/worktree', 'main',
                    'local-operator/j1-parent-test', 'safe', 'fingerprint', 'FROZEN', '{}', 'test')
                """)) {
            workspace.setObject(1, WORKSPACE_ID);
            workspace.setObject(2, BOARD_ID);
            workspace.executeUpdate();
        }
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":"
                + postgres.getPassword() + "@" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String resource) throws Exception {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("db/migration/" + resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + resource);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(
                ("j1-parent-reader:" + value).getBytes(StandardCharsets.UTF_8));
    }

    private enum Mode {
        VALID,
        MISSING_RECEIPT,
        RECEIPT_DIGEST_TAMPER,
        RECEIPT_BODY_TAMPER,
        CLAIM_HASH_TAMPER,
        ARTIFACT_SCOPE_TAMPER
    }

    private record Scenario(
            Command command,
            UUID parentStepId,
            UUID parentTaskId,
            UUID artifactId,
            UUID receiptId
    ) {
    }
}
