package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.WorkspaceCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceService;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaAssistantContextVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaJourneyLauncherAdapter;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Availability;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Testcontainers
class QaAssistantWorkspaceIntegrationPostgresTest {

    private static final UUID BOARD_ID = UUID.fromString(
        "41800000-0000-0000-0000-000000000010");
    private static final UUID TASK_ID = UUID.fromString(
        "41800000-0000-0000-0000-000000000011");
    private static final UUID WORKSPACE_RUN_ID = UUID.fromString(
        "41800000-0000-0000-0000-000000000012");
    private static final UUID WORKSPACE_STEP_ID = UUID.fromString(
        "41800000-0000-0000-0000-000000000013");
    private static final String HASH = "a".repeat(64);
    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void realRunApprovalAndContextRemainExactAfterRetriesAndReconnects() throws Exception {
        AssistantScope scope = QaAssistantTestFixtures.scope();
        AssistantPlan dangerousPlan = dangerousPlan();
        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            execute(connection, "ALTER TABLE agent_task_workspace_checks "
                + "ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL "
                + "DEFAULT 'VERIFIED_CURRENT_PATH', "
                + "ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN "
                + "NOT NULL DEFAULT FALSE");
            apply(connection, "V362__Create_workspace_verification_state_machines.sql");
            apply(connection, "V363__Create_requirement_to_tests_journey.sql");
            apply(connection, "V375__Bind_qa_assistant_to_workspace_execution.sql");
            apply(connection, "V379__Bind_j1_verified_context_and_change_set_approval.sql");
            apply(connection, "V387__Create_durable_change_set_context_capture.sql");
            seedWorkspace(connection, scope);
        }

        DatabaseClient database = databaseClient();
        AtomicReference<RequestIdentity> actor = new AtomicReference<>(identity("requester"));
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        when(identities.getCurrentTrustedIdentity())
            .thenAnswer(ignored -> Mono.defer(() -> Mono.just(actor.get())));
        QaAssistantApprovalWorkflow approvals = new QaAssistantApprovalWorkflow(
            database, identities);

        UUID approvalId = UUID.fromString("41800000-0000-0000-0000-000000000020");
        QaAssistantApprovalWorkflow.ApprovalRequestCommand approvalRequest =
            new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                approvalId, scope, dangerousPlan.planHash(), "approval-request-exact");
        QaAssistantApprovalWorkflow.ApprovalView requested = approvals.request(approvalRequest)
            .block(WAIT);
        QaAssistantApprovalWorkflow.ApprovalView requestReplay = approvals.request(approvalRequest)
            .block(WAIT);
        assertSameApprovalData(requested, requestReplay);

        QaAssistantApprovalWorkflow.ApprovalDecisionCommand decision =
            new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                UUID.fromString("41800000-0000-0000-0000-000000000021"), approvalId,
                scope, dangerousPlan.planHash(),
                QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED,
                "Проверяющий сверил область и опасные действия",
                "approval-decision-exact");
        RuntimeException sameActor = assertThrows(RuntimeException.class, () ->
            approvals.decide(decision).block(WAIT));
        assertTrue(hasMessage(sameActor, "independent reviewer"));

        actor.set(identity("reviewer"));
        QaAssistantApprovalWorkflow.ApprovalView approved = approvals.decide(decision)
            .block(WAIT);
        assertNotNull(approved);
        assertEquals(QaAssistantApprovalWorkflow.ApprovalStatus.APPROVED, approved.status());
        assertSameApprovalData(approved, approvals.decide(decision).block(WAIT));
        assertThrows(RuntimeException.class, () -> approvals.decide(
            new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                decision.decisionId(), decision.approvalId(), decision.scope(),
                decision.planHash(), decision.decision(), "Подменённая причина",
                decision.idempotencyKey())
        ).block(WAIT));

        DangerousRunApprovalClaim claim = new DangerousRunApprovalClaim(
            approvalId, approved.serverReceiptRef());
        VerifiedRunApproval verifiedApproval = approvals.verify(scope, dangerousPlan, claim)
            .block(WAIT);
        assertNotNull(verifiedApproval);
        assertNull(approvals.verify(
            scope, dangerousPlan,
            new DangerousRunApprovalClaim(approvalId, "0".repeat(64))
        ).block(WAIT));

        AgentTaskWorkspaceService workspaceService = mock(AgentTaskWorkspaceService.class);
        when(workspaceService.startRun(eq(scope.workspaceId()), any()))
            .thenAnswer(ignored -> {
                try (Connection connection = connection()) {
                    WorkspaceCommand command = ignored.getArgument(1, WorkspaceCommand.class);
                    assertEquals("requester-418", command.actor());
                    seedWorkspaceRun(connection, scope, command.journeyAuthority());
                }
                AgentTaskWorkspace workspace = new AgentTaskWorkspace();
                workspace.setId(scope.workspaceId());
                workspace.setLastRunId(WORKSPACE_RUN_ID);
                return Mono.just(workspace);
            });
        Availability capabilityExecutors = mock(Availability.class);
        when(capabilityExecutors.requireExecutable(any())).thenReturn(Mono.empty());
        SecurityContextAccessor identity = mock(SecurityContextAccessor.class);
        when(identity.getCurrentTrustedIdentity()).thenReturn(Mono.just(
                new RequestIdentity("requester@example.test", "requester-418", List.of(), List.of())));
        WorkspaceQaJourneyLauncherAdapter launcher = new WorkspaceQaJourneyLauncherAdapter(
            workspaceService, database, new ObjectMapper().findAndRegisterModules(),
            capabilityExecutors, identity);
        List<String> stepCodes = dangerousPlan.steps().stream()
            .map(PlanStep::stepCode).toList();
        RunBinding binding = binding(scope, dangerousPlan, verifiedApproval, stepCodes);
        StartRunRequest start = new StartRunRequest(
            UUID.fromString("41800000-0000-0000-0000-000000000022"),
            "workspace-run-exact", scope, binding, stepCodes, Instant.now());

        OfficialRunHandle handle = launcher.start(start).block(WAIT);
        assertNotNull(handle);
        assertEquals(handle, launcher.start(start).block(WAIT));
        verify(workspaceService, times(1)).startRun(eq(scope.workspaceId()), any());
        OfficialRunProgressClaim emptyProgress = launcher.fetchOfficialProgress(handle)
            .block(WAIT);
        assertNotNull(emptyProgress);
        assertEquals(RunStatus.RUNNING, emptyProgress.status());

        RunBinding replacement = replacementBinding(binding);
        IllegalStateException rebound = assertThrows(IllegalStateException.class, () ->
            launcher.start(new StartRunRequest(
                start.runId(), start.idempotencyKey(), start.scope(), replacement,
                start.orderedStepCodes(), start.requestedAt()
            )).block(WAIT));
        assertEquals("QA_ASSISTANT_RUN_BINDING_REPLAY_MISMATCH", rebound.getMessage());

        EvidenceRef changedEvidence = new EvidenceRef(
            handle.acceptedEvidence().evidenceId(), handle.acceptedEvidence().scopeHash(),
            handle.acceptedEvidence().kind(), handle.acceptedEvidence().contentHash(),
            handle.acceptedEvidence().integrity(), handle.acceptedEvidence().source(),
            "changed-subject", handle.acceptedEvidence().observedAt());
        SecurityException changedHandle = assertThrows(SecurityException.class, () ->
            launcher.fetchOfficialProgress(new OfficialRunHandle(
                handle.provider(), handle.externalRunId(), handle.bindingHash(),
                changedEvidence, handle.acceptedAt()
            )).block(WAIT));
        assertEquals("QA_ASSISTANT_RUN_HANDLE_REBINDING_DENIED", changedHandle.getMessage());

        UUID evidenceId = UUID.fromString("41800000-0000-0000-0000-000000000030");
        ContextRows contextRows;
        try (Connection connection = connection()) {
            contextRows = seedVerifiedContext(connection, scope, evidenceId);
            assertSqlState(() -> execute(connection, """
                UPDATE agent_qa_assistant_run_bindings
                SET plan_hash = '%s'
                WHERE assistant_run_id = '%s'
                """.formatted("b".repeat(64), start.runId())), "23514");
        }

        WorkspaceQaAssistantContextVerifier contextVerifier =
            new WorkspaceQaAssistantContextVerifier(database);
        List<VerifiedContext> context = contextVerifier.verify(scope, List.of(
            new ContextClaim(
                ContextKind.OPENAPI_SNAPSHOT,
                contextRows.primaryArtifactId().toString(), evidenceId.toString())
        )).block(WAIT);
        assertNotNull(context);
        assertEquals(contextRows.primaryHash(), context.getFirst().artifactHash());

        SecurityException otherArtifact = assertThrows(SecurityException.class, () ->
            contextVerifier.verify(scope, List.of(new ContextClaim(
                ContextKind.OPENAPI_SNAPSHOT,
                contextRows.secondaryArtifactId().toString(), evidenceId.toString()
            ))).block(WAIT));
        assertEquals("QA_ASSISTANT_CONTEXT_NOT_VERIFIED", otherArtifact.getMessage());
        AssistantScope wrongScope = new AssistantScope(
            scope.tenantId(), UUID.randomUUID(), scope.sessionId(), scope.workspaceId());
        assertThrows(SecurityException.class, () -> contextVerifier.verify(
            wrongScope, List.of(new ContextClaim(
                ContextKind.OPENAPI_SNAPSHOT,
                contextRows.primaryArtifactId().toString(), evidenceId.toString()))
        ).block(WAIT));

        ExpiredApproval expired;
        try (Connection connection = connection()) {
            expired = seedExpiredApproval(connection, scope, dangerousPlan.planHash(), true);
        }
        actor.set(identity("reviewer"));
        DangerousRunApprovalClaim expiredClaim = new DangerousRunApprovalClaim(
            expired.approvalId(), expired.decisionHash());
        assertNull(approvals.verify(scope, dangerousPlan, expiredClaim)
            .block(WAIT));
        QaAssistantApprovalWorkflow.ApprovalDecisionCommand expiredReplay =
            new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                expired.decisionId(), expired.approvalId(), scope, dangerousPlan.planHash(),
                QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED,
                expired.reason(), expired.idempotencyKey());
        assertEquals(expired.decisionHash(), approvals.decide(expiredReplay)
            .block(WAIT).serverReceiptRef());

        try (Connection connection = connection()) {
            ExpiredApproval pending = seedExpiredApproval(
                connection, scope, dangerousPlan.planHash(), false);
            QaAssistantApprovalWorkflow.ApprovalDecisionCommand lateDecision =
                new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                    pending.decisionId(), pending.approvalId(), scope,
                    dangerousPlan.planHash(),
                    QaAssistantApprovalWorkflow.ApprovalDecision.APPROVED,
                    pending.reason(), pending.idempotencyKey());
            RuntimeException expiredError = assertThrows(RuntimeException.class, () ->
                approvals.decide(lateDecision).block(WAIT));
            assertTrue(hasMessage(expiredError, "approval request expired"));
        }
    }

    private AssistantPlan dangerousPlan() {
        QaAssistantTestFixtures.InMemoryRepository repository =
            new QaAssistantTestFixtures.InMemoryRepository();
        return QaAssistantTestFixtures.ready(
            QaAssistantTestFixtures.service(
                repository, new QaAssistantTestFixtures.FakeLauncher()),
            QaIntent.J5_API_ACCESS_SECURITY
        ).latestPlan().orElseThrow();
    }

    private RunBinding binding(
        AssistantScope scope,
        AssistantPlan plan,
        VerifiedRunApproval approval,
        List<String> steps
    ) {
        RunBinding draft = new RunBinding(
            scope.scopeHash(), plan.intent(), plan.planHash(), approval.approvalHash(),
            QaAssistantHashing.stepSetHash(steps), NO_HASH);
        return new RunBinding(
            draft.scopeHash(), draft.intent(), draft.planHash(), draft.approvalHash(),
            draft.stepSetHash(), QaAssistantHashing.bindingHash(draft));
    }

    private RunBinding replacementBinding(RunBinding original) {
        RunBinding draft = new RunBinding(
            original.scopeHash(), original.intent(), "b".repeat(64),
            original.approvalHash(), original.stepSetHash(), NO_HASH);
        return new RunBinding(
            draft.scopeHash(), draft.intent(), draft.planHash(), draft.approvalHash(),
            draft.stepSetHash(), QaAssistantHashing.bindingHash(draft));
    }

    private RequestIdentity identity(String id) {
        return RequestIdentity.authenticated(
            id, id, List.of("QA_LEAD"), List.of("ORCHESTRATION_APPROVE"),
            List.of(QaAssistantTestFixtures.scope().projectId().toString()),
            List.of(QaAssistantTestFixtures.scope().tenantId()));
    }

    private void seedWorkspace(Connection connection, AssistantScope scope) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
            INSERT INTO agent_runtime_task_boards(
                id, tenant_id, project_id, workspace_id, session_id, name
            ) VALUES (?, ?, ?, ?, ?, 'ORCH-418 integration')
            """)) {
            board.setObject(1, BOARD_ID);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
            INSERT INTO agent_runtime_tasks(id, board_id, status, claim_version)
            VALUES (?, ?, 'SUCCEEDED', 0)
            """)) {
            task.setObject(1, TASK_ID);
            task.setObject(2, BOARD_ID);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_id, status, repo_root, worktree_path,
                base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                runtime_profile_status, runtime_profile_json
            ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main',
                'local-operator/orch-418', 'safe', 'fingerprint', 'READY', '{}')
            """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, BOARD_ID);
            workspace.setObject(3, TASK_ID);
            workspace.executeUpdate();
        }
    }

    private void seedWorkspaceRun(
        Connection connection,
        AssistantScope scope,
        Authority authority
    ) throws Exception {
        Map<String, Object> authorityJson = Map.of(
            "schemaVersion", "workspace-journey-authority-v1",
            "scopeHash", authority.scopeHash(),
            "planHash", authority.planHash(),
            "bindingHash", authority.bindingHash(),
            "contextReferences", List.of()
        );
        String inputJson = new ObjectMapper().writeValueAsString(
            Map.of("workspaceJourneyAuthority", authorityJson));
        String planJson = new ObjectMapper().writeValueAsString(Map.of(
            "steps", List.of(
                Map.of("stepKey", "actual-1", "inputJson", inputJson),
                Map.of("stepKey", "actual-2", "inputJson", inputJson),
                Map.of("stepKey", "actual-3", "inputJson", inputJson)
            )
        ));
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_task_workspace_runs(
                id, workspace_id, board_id, route_id, route_journey,
                route_schema_version, route_definition_id, route_definition_version,
                route_definition_hash, route_snapshot_hash, route_snapshot_json,
                runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                runtime_profile_json, idempotency_key, plan_hash, plan_json,
                tenant_id, project_id, session_id, created_by
            ) VALUES (?, ?, ?, ?, 'J5_SECURITY_REVIEW', 1, 'workspace.j5.test', 1,
                ?, ?, '{}', 'safe', 'fingerprint', ?, '{}', 'workspace-route:j5',
                ?, ?, ?, ?, ?, 'qa-assistant')
            """)) {
            statement.setObject(1, WORKSPACE_RUN_ID);
            statement.setObject(2, scope.workspaceId());
            statement.setObject(3, BOARD_ID);
            statement.setObject(4, UUID.randomUUID());
            statement.setString(5, HASH);
            statement.setString(6, HASH);
            statement.setString(7, HASH);
            statement.setString(8, HASH);
            statement.setString(9, planJson);
            statement.setString(10, scope.tenantId());
            statement.setObject(11, scope.projectId());
            statement.setObject(12, scope.sessionId());
            statement.executeUpdate();
        }
    }

    private ContextRows seedVerifiedContext(
        Connection connection,
        AssistantScope scope,
        UUID evidenceId
    ) throws Exception {
        UUID first = UUID.fromString("41800000-0000-0000-0000-000000000031");
        UUID second = UUID.fromString("41800000-0000-0000-0000-000000000032");
        UUID receiptId = UUID.fromString("41800000-0000-0000-0000-000000000033");
        ObjectMapper contextMapper = new ObjectMapper().findAndRegisterModules();
        String firstPayload = contextMapper.writeValueAsString(Map.of(
            "schemaVersion", "qa-context-openapi-snapshot-v1",
            "specificationId", "orders-api",
            "specificationVersion", "1.0",
            "documentHash", "1".repeat(64),
            "endpoints", List.of(Map.of(
                "operationId", "getOrder",
                "pathTemplate", "/orders/{orderId}",
                "method", "GET",
                "sensitivity", "SENSITIVE",
                "requestSchemaHash", "",
                "responseSchemaHash", "2".repeat(64),
                "pathParameters", List.of("orderId"),
                "resourceIdentifierParameters", List.of("orderId"))),
            "observedAt", "2026-07-12T10:00:00Z"));
        String secondPayload = contextMapper.writeValueAsString(Map.of(
            "schemaVersion", "qa-context-openapi-snapshot-v1",
            "specificationId", "unrelated-api",
            "specificationVersion", "1.0",
            "documentHash", "3".repeat(64),
            "endpoints", List.of(Map.of(
                "operationId", "getOther",
                "pathTemplate", "/other/{otherId}",
                "method", "GET",
                "sensitivity", "PUBLIC",
                "requestSchemaHash", "",
                "responseSchemaHash", "4".repeat(64),
                "pathParameters", List.of("otherId"),
                "resourceIdentifierParameters", List.of("otherId"))),
            "observedAt", "2026-07-12T10:00:00Z"));
        String firstHash = sha256(firstPayload);
        String secondHash = sha256(secondPayload);
        Instant verifiedAt = Instant.now();
        try (PreparedStatement step = connection.prepareStatement("""
            INSERT INTO agent_task_workspace_run_steps(
                id, run_id, step_key, queue_task_id, capability_id,
                capability_version, capability_type, assigned_agent,
                capability_profile, input_payload_json, input_hash
            ) VALUES (?, ?, 'context', ?, 'context-proof', '1', 'SYSTEM_AGENT',
                'context-verifier', 'TASK_WORKER', '{}', ?)
            """)) {
            step.setObject(1, WORKSPACE_STEP_ID);
            step.setObject(2, WORKSPACE_RUN_ID);
            step.setObject(3, TASK_ID);
            step.setString(4, HASH);
            step.executeUpdate();
        }
        insertArtifact(connection, first, scope, firstPayload, firstHash, verifiedAt.minusSeconds(1));
        insertArtifact(connection, second, scope, secondPayload, secondHash, verifiedAt.minusSeconds(1));
        String artifacts = new ObjectMapper().writeValueAsString(List.of(
            Map.of("artifactId", first.toString(), "artifactType", "qa.context.openapi-snapshot",
                "contentHash", firstHash, "size", firstPayload.getBytes(StandardCharsets.UTF_8).length,
                "verificationId", "context-proof"),
            Map.of("artifactId", second.toString(), "artifactType", "qa.context.openapi-snapshot",
                "contentHash", secondHash, "size", secondPayload.getBytes(StandardCharsets.UTF_8).length,
                "verificationId", "context-proof")
        ));
        try (PreparedStatement receipt = connection.prepareStatement("""
            INSERT INTO agent_task_workspace_step_receipts(
                receipt_id, run_id, step_id, task_id, board_id, worker_id,
                fencing_token, capability_id, capability_version, input_hash,
                output_hash, outcome, exit_code, artifacts_json, verifier_id,
                verification_evidence_hash, verified_at, receipt_digest, receipt_json
            ) VALUES (?, ?, ?, ?, ?, 'context-worker', 0, 'context-proof', '1', ?,
                ?, 'SUCCEEDED', 0, ?, 'database-verifier', ?, ?, ?, '{}')
            """)) {
            receipt.setObject(1, receiptId);
            receipt.setObject(2, WORKSPACE_RUN_ID);
            receipt.setObject(3, WORKSPACE_STEP_ID);
            receipt.setObject(4, TASK_ID);
            receipt.setObject(5, BOARD_ID);
            receipt.setString(6, HASH);
            receipt.setString(7, firstHash);
            receipt.setString(8, artifacts);
            receipt.setString(9, HASH);
            receipt.setObject(10, OffsetDateTime.ofInstant(verifiedAt, ZoneOffset.UTC));
            receipt.setString(11, HASH);
            receipt.executeUpdate();
        }
        try (PreparedStatement evidence = connection.prepareStatement("""
            SELECT id FROM accept_workspace_execution_evidence(?, ?, 'CONTEXT', ?)
            """)) {
            evidence.setObject(1, evidenceId);
            evidence.setObject(2, receiptId);
            evidence.setString(3, "context-evidence-exact");
            try (ResultSet result = evidence.executeQuery()) {
                assertTrue(result.next());
                assertEquals(evidenceId, result.getObject(1, UUID.class));
            }
        }
        return new ContextRows(first, second, firstHash);
    }

    private void insertArtifact(
        Connection connection,
        UUID artifactId,
        AssistantScope scope,
        String payload,
        String hash,
        Instant createdAt
    ) throws SQLException {
        try (PreparedStatement artifact = connection.prepareStatement("""
            INSERT INTO agent_task_workspace_execution_artifacts(
                artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                tenant_id, project_id, session_id, artifact_type, content_hash,
                content_size, payload_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'qa.context.openapi-snapshot', ?, ?, ?, ?)
            """)) {
            artifact.setObject(1, artifactId);
            artifact.setObject(2, scope.workspaceId());
            artifact.setObject(3, BOARD_ID);
            artifact.setObject(4, WORKSPACE_RUN_ID);
            artifact.setObject(5, WORKSPACE_STEP_ID);
            artifact.setObject(6, TASK_ID);
            artifact.setString(7, scope.tenantId());
            artifact.setObject(8, scope.projectId());
            artifact.setObject(9, scope.sessionId());
            artifact.setString(10, hash);
            artifact.setLong(11, payload.getBytes(StandardCharsets.UTF_8).length);
            artifact.setString(12, payload);
            artifact.setObject(13, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
            artifact.executeUpdate();
        }
    }

    private ExpiredApproval seedExpiredApproval(
        Connection connection,
        AssistantScope scope,
        String planHash,
        boolean withDecision
    ) throws SQLException {
        UUID approvalId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        String requestKey = "expired-request-" + approvalId;
        String decisionKey = "expired-decision-" + decisionId;
        String reason = "Повтор уже сохранённого решения";
        String reasonHash = QaAssistantHashing.derivedHash(
            "qa-assistant-approval-reason-v1", List.of(reason));
        OffsetDateTime requestedAt = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(40);
        OffsetDateTime expiresAt = requestedAt.plusMinutes(30);
        OffsetDateTime decidedAt = requestedAt.plusMinutes(1);
        try (PreparedStatement request = connection.prepareStatement("""
            WITH value AS (
                SELECT ?::UUID approval_id, ?::UUID workspace_id, ?::VARCHAR tenant_id,
                       ?::UUID project_id, ?::UUID session_id, ?::CHAR(64) scope_hash,
                       ?::CHAR(64) plan_hash, 'requester'::VARCHAR requested_by,
                       ?::VARCHAR idempotency_key, ?::TIMESTAMPTZ requested_at,
                       ?::TIMESTAMPTZ expires_at
            )
            INSERT INTO agent_qa_assistant_approval_requests(
                approval_id, workspace_id, tenant_id, project_id, session_id,
                scope_hash, plan_hash, requested_by, idempotency_key,
                requested_at, expires_at, request_hash
            ) SELECT value.*,
                qa_assistant_approval_request_hash(
                    approval_id, workspace_id, tenant_id, project_id, session_id,
                    scope_hash, plan_hash, requested_by, idempotency_key,
                    requested_at, expires_at
                )
              FROM value
            """)) {
            request.setObject(1, approvalId);
            request.setObject(2, scope.workspaceId());
            request.setString(3, scope.tenantId());
            request.setObject(4, scope.projectId());
            request.setObject(5, scope.sessionId());
            request.setString(6, scope.scopeHash());
            request.setString(7, planHash);
            request.setString(8, requestKey);
            request.setObject(9, requestedAt);
            request.setObject(10, expiresAt);
            request.executeUpdate();
        }
        String decisionHash = "";
        if (withDecision) {
            try (PreparedStatement decision = connection.prepareStatement("""
                WITH value AS (
                    SELECT ?::UUID decision_id, ?::UUID approval_id,
                           'APPROVED'::VARCHAR decision, 'reviewer'::VARCHAR decided_by,
                           ?::CHAR(64) reason_hash, ?::VARCHAR idempotency_key,
                           ?::TIMESTAMPTZ decided_at
                )
                INSERT INTO agent_qa_assistant_approval_decisions(
                    decision_id, approval_id, decision, decided_by, reason_hash,
                    idempotency_key, decided_at, decision_hash
                ) SELECT value.*,
                    qa_assistant_approval_decision_hash(
                        value.decision_id, value.approval_id, request.request_hash,
                        value.decision, value.decided_by, value.reason_hash,
                        value.idempotency_key, value.decided_at
                    )
                  FROM value
                  JOIN agent_qa_assistant_approval_requests request USING (approval_id)
                RETURNING decision_hash
                """)) {
                decision.setObject(1, decisionId);
                decision.setObject(2, approvalId);
                decision.setString(3, reasonHash);
                decision.setString(4, decisionKey);
                decision.setObject(5, decidedAt);
                try (ResultSet result = decision.executeQuery()) {
                    assertTrue(result.next());
                    decisionHash = result.getString(1).trim();
                }
            }
        }
        return new ExpiredApproval(
            approvalId, decisionId, decisionKey, reason, decisionHash);
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private boolean hasMessage(Throwable error, String expected) {
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains(expected)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void assertSameApprovalData(
        QaAssistantApprovalWorkflow.ApprovalView expected,
        QaAssistantApprovalWorkflow.ApprovalView actual
    ) {
        assertNotNull(actual);
        assertEquals(expected.approvalId(), actual.approvalId());
        assertEquals(expected.scope(), actual.scope());
        assertEquals(expected.planHash(), actual.planHash());
        assertEquals(expected.requestedBy(), actual.requestedBy());
        assertEquals(expected.requestedAt(), actual.requestedAt());
        assertEquals(expected.expiresAt(), actual.expiresAt());
        assertEquals(expected.status(), actual.status());
        assertEquals(expected.decisionId(), actual.decisionId());
        assertEquals(expected.decidedBy(), actual.decidedBy());
        assertEquals(expected.decidedAt(), actual.decidedAt());
        assertEquals(expected.serverReceiptRef(), actual.serverReceiptRef());
        assertTrue(!actual.databaseNow().isBefore(expected.databaseNow()));
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":"
            + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall call, String expected) {
        SQLException error = assertThrows(SQLException.class, call::run);
        assertEquals(expected, error.getSQLState());
    }

    private record ContextRows(
        UUID primaryArtifactId,
        UUID secondaryArtifactId,
        String primaryHash
    ) { }

    private record ExpiredApproval(
        UUID approvalId,
        UUID decisionId,
        String idempotencyKey,
        String reason,
        String decisionHash
    ) { }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
